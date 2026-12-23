#!/usr/bin/env python3
"""Turn Termux .deb packages (and bootstrap zips) into Android jniLibs.

Usage:
    scripts/install-termux-libs.py --debs ~/Downloads --bootstrap ~/Downloads

Why this exists: Android only extracts files named lib*.so from an APK, and the dynamic
linker looks libraries up by their DT_SONAME. Termux ships versioned sonames
(libssl.so.4, libz.so.1.4, libreadline.so.8.3), so this script rewrites the DT_NEEDED
strings in place to the unversioned name and renames the files to match.
"""
import argparse, glob, os, shutil, struct, subprocess, sys, tarfile, tempfile, zipfile

BINARIES = {           # termux path -> jniLibs name
    'bin/php-cgi':  'libphp-cgi.so',
    'bin/node':     'libnode.so',
    'bin/python3':  'libpython.so',
}
# Libraries only reachable from Python's lib-dynload modules (pyexpat -> libexpat, ...).
# Without them the app falls back to the older system copies and imports fail with a
# "cannot locate symbol" error.
EXTRA_LIBS = ['libexpat.so', 'libuuid.so', 'libsqlite3.so', 'libz.so', 'libbz2.so', 'liblzma.so',
              'libffi.so', 'libssl.so', 'libcrypto.so', 'libncursesw.so', 'libreadline.so']

MODULES = []  # Apache is gone: the app serves sites with its own Java server
_UNUSED_MODULES = ['mod_mpm_prefork', 'mod_dir', 'mod_mime', 'mod_authz_core', 'mod_rewrite',
           'mod_proxy', 'mod_proxy_http', 'mod_proxy_fcgi', 'mod_unixd', 'mod_authz_host',
           'mod_log_config']
SYSTEM = {'libc.so', 'libm.so', 'libdl.so', 'liblog.so', 'libandroid.so', 'libstdc++.so'}


def elf_sections(d):
    is64 = d[4] == 2
    if is64:
        shoff = struct.unpack_from('<Q', d, 0x28)[0]
        shentsize = struct.unpack_from('<H', d, 0x3a)[0]
        shnum = struct.unpack_from('<H', d, 0x3c)[0]
    else:
        shoff = struct.unpack_from('<I', d, 0x20)[0]
        shentsize = struct.unpack_from('<H', d, 0x2e)[0]
        shnum = struct.unpack_from('<H', d, 0x30)[0]
    secs = []
    for i in range(shnum):
        off = shoff + i * shentsize
        if is64:
            name, typ, flags, addr, offset, size, link, info, align, entsize = \
                struct.unpack_from('<IIQQQQIIQQ', d, off)
        else:
            name, typ, flags, addr, offset, size, link, info, align, entsize = \
                struct.unpack_from('<IIIIIIIIII', d, off)
        secs.append((typ, offset, size, link))
    return is64, secs


def dynamic_soname(d):
    """DT_SONAME (tag 14) - the name other libraries resolve this one by."""
    if d[:4] != b'\x7fELF':
        return None
    is64, secs = elf_sections(d)
    dyn = [s for s in secs if s[0] == 6]
    if not dyn:
        return None
    _, doff, dsize, dlink = dyn[0]
    soff = secs[dlink][1]
    step = 16 if is64 else 8
    for p in range(doff, doff + dsize, step):
        tag, val = (struct.unpack_from('<qQ', d, p) if is64
                    else struct.unpack_from('<iI', d, p))
        if tag == 0:
            break
        if tag == 14:
            st = soff + val
            return d[st:d.index(b'\0', st)].decode('utf-8', 'replace')
    return None


def dynamic_needed(d):
    if d[:4] != b'\x7fELF':
        return []
    is64, secs = elf_sections(d)
    dyn = [s for s in secs if s[0] == 6]
    if not dyn:
        return []
    _, doff, dsize, dlink = dyn[0]
    soff = secs[dlink][1]
    out, step = [], 16 if is64 else 8
    for p in range(doff, doff + dsize, step):
        tag, val = (struct.unpack_from('<qQ', d, p) if is64
                    else struct.unpack_from('<iI', d, p))
        if tag == 0:
            break
        if tag == 1:
            s = soff + val
            out.append(d[s:d.index(b'\0', s)].decode('utf-8', 'replace'))
    return out


def base_name(soname):
    """libssl.so.4 -> libssl.so ; libreadline.so.8.3 -> libreadline.so ; mod_proxy.so -> libmod_proxy.so"""
    if soname.startswith('mod_') and soname.endswith('.so'):
        return 'lib' + soname
    if '.so.' in soname:
        return soname.split('.so.')[0] + '.so'
    return soname


def patch_elf(path):
    """Rewrite versioned DT_NEEDED strings to their unversioned form, in place."""
    d = bytearray(open(path, 'rb').read())
    changed = False
    names = list(dynamic_needed(bytes(d)))
    own = dynamic_soname(bytes(d))
    if own:
        names.append(own)
    for soname in names:
        short = base_name(soname)
        if short == soname:
            continue
        needle = soname.encode() + b'\0'
        replacement = short.encode().ljust(len(needle), b'\0')
        idx = d.find(needle)
        while idx != -1:
            d[idx:idx + len(needle)] = replacement
            changed = True
            idx = d.find(needle, idx + len(needle))
    if changed:
        open(path, 'wb').write(bytes(d))
        if not verify_elf(path):
            raise SystemExit(f"patch broke {path}: verneed/DT_NEEDED mismatch")
    return changed


def verify_elf(path):
    """Every verneed entry must name a library that is also in DT_NEEDED, otherwise the Android
    linker refuses to load the file ("cannot find ... from verneed ... in DT_NEEDED list")."""
    d = open(path, 'rb').read()
    if d[:4] != b'\x7fELF' or d[4] != 2:
        return True
    try:
        is64, secs = elf_sections(d)
        dyn = [s for s in secs if s[0] == 6][0]
        stroff = secs[dyn[3]][1]
        needed = set()
        for p in range(dyn[1], dyn[1] + dyn[2], 16):
            tag, val = struct.unpack_from('<qQ', d, p)
            if tag == 0:
                break
            if tag == 1:
                st = stroff + val
                needed.add(d[st:d.index(b'\0', st)].decode('utf-8', 'replace'))
        vn = [s for s in secs if s[0] == 0x6ffffffe]
        if not vn:
            return True
        cur = vn[0][1]
        while True:
            _, _, fileoff, _, nxt = struct.unpack_from('<HHIII', d, cur)
            st = stroff + fileoff
            name = d[st:d.index(b'\0', st)].decode('utf-8', 'replace')
            if name not in needed:
                return False
            if nxt == 0:
                return True
            cur += nxt
    except Exception:
        return True


def pool_lookup(prefixes, name):
    """First match for a library across the extracted packages."""
    for prefix in prefixes:
        for base, dirs, files in os.walk(prefix):
            for candidate in files:
                if candidate == name or base_name(candidate) == name:
                    return os.path.join(base, candidate)
    return None


def extract_deb(deb, dest):
    os.makedirs(dest, exist_ok=True)
    subprocess.run(['ar', 'x', os.path.abspath(deb)], cwd=dest, check=True)
    data = [p for p in os.listdir(dest) if p.startswith('data.tar')][0]
    with tarfile.open(os.path.join(dest, data)) as t:
        t.extractall(dest)
    os.remove(os.path.join(dest, data))
    for p in list(os.listdir(dest)):
        if p.startswith('control.tar') or p == 'debian-binary':
            os.remove(os.path.join(dest, p))
    return os.path.join(dest, 'data/data/com.termux/files/usr')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--debs', default='~/Downloads', help='folder with the .deb files')
    ap.add_argument('--bootstrap', default=None, help='folder with bootstrap-<abi>.zip')
    ap.add_argument('--out', default='app/src/main/jniLibs')
    ap.add_argument('--assets', default='app/src/main/assets')
    args = ap.parse_args()

    debs = os.path.expanduser(args.debs)
    work = tempfile.mkdtemp()
    pools = {'aarch64': [], 'arm': []}

    for deb in sorted(glob.glob(os.path.join(debs, '*.deb'))):
        name = os.path.basename(deb)
        abi = 'arm' if name.endswith('_arm.deb') else 'aarch64'
        prefix = extract_deb(deb, os.path.join(work, name[:-4]))
        pools[abi].append(prefix)
        print(f"  + {name} [{abi}]")

    if args.bootstrap:
        for abi, suffix in (('aarch64', 'aarch64'), ('arm', 'arm')):
            zpath = os.path.join(os.path.expanduser(args.bootstrap), f'bootstrap-{suffix}.zip')
            if not os.path.exists(zpath):
                continue
            dest = os.path.join(work, f'boot-{abi}')
            os.makedirs(dest, exist_ok=True)
            with zipfile.ZipFile(zpath) as z:
                for member in z.namelist():
                    if member.startswith('lib/') and member.endswith('.so') or '.so.' in member:
                        z.extract(member, dest)
            pools[abi].append(dest)
            print(f"  + {os.path.basename(zpath)} [{abi}] libs")

    for abi, outabi in (('aarch64', 'arm64-v8a'), ('arm', 'armeabi-v7a')):
        outdir = os.path.join(args.out, outabi)
        os.makedirs(outdir, exist_ok=True)

        # library pool: soname -> file
        pool = {}
        for prefix in pools[abi]:
            for libdir in (os.path.join(prefix, 'lib'), prefix):
                if not os.path.isdir(libdir):
                    continue
                for f in os.listdir(libdir):
                    if '.so' not in f or f.endswith('.a') or f.startswith('ossl'):
                        continue
                    src = os.path.join(libdir, f)
                    if not os.path.isfile(src):
                        continue
                    for soname in dynamic_needed(open(src, 'rb').read()) or [f]:
                        pass
                    pool.setdefault(base_name(f), src)

        # binaries
        roots = {k: v for k, v in zip(('aarch64', 'arm'), ([p for p in pools[k] if 'bin' in os.path.join(p, 'bin')] for k in ('aarch64', 'arm')))}
        targets = []
        for prefix in pools[abi]:
            for rel, jniname in BINARIES.items():
                src = os.path.join(prefix, rel)
                if os.path.isfile(src):
                    targets.append((src, jniname))
            moddir = os.path.join(prefix, 'libexec/apache2')
            if os.path.isdir(moddir):
                for m in MODULES:
                    src = os.path.join(moddir, m + '.so')
                    if os.path.isfile(src):
                        targets.append((src, 'lib' + m + '.so'))

        resolved, unresolved = set(), set()

        def place(elf, jniname):
            dst = os.path.join(outdir, jniname)
            shutil.copyfile(elf, dst)
            os.chmod(dst, 0o755)
            patch_elf(dst)
            for soname in dynamic_needed(open(dst, 'rb').read()):
                if soname in SYSTEM or soname.startswith('libc.so'):
                    continue
                name = base_name(soname)
                if name in resolved:
                    continue
                src = pool.get(name)
                if not src:
                    unresolved.add(soname)
                    continue
                resolved.add(name)
                place(src, name)

        for src, jniname in targets:
            place(src, jniname)

        print(f"[{outabi}] placed {len(os.listdir(outdir))} files, "
              f"{len(unresolved)} unresolved: {' '.join(sorted(unresolved)) or 'none'}")

    # npm (optional): if an "npm" package was downloaded, ship its CLI as assets/npm.zip
    for abi in ('aarch64', 'arm'):
        for prefix in pools[abi]:
            npm_cli = os.path.join(prefix, 'lib/node_modules/npm/bin/npm-cli.js')
            if not os.path.isfile(npm_cli):
                continue
            target = os.path.join(args.assets, 'npm.zip')
            root = os.path.join(prefix, 'lib/node_modules/npm')
            with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED) as z:
                for base, dirs, files in os.walk(root):
                    dirs[:] = [d for d in dirs if d not in ('test', 'tests', '__pycache__')]
                    for name in files:
                        full = os.path.join(base, name)
                        z.write(full, os.path.relpath(full, os.path.dirname(root)))
            print(f"  npm -> {target} ({abi})")
            break
        else:
            continue
        break

    # extra libraries that only the python extension modules need (pyexpat -> libexpat, ...)
    for abi, outdir in (('aarch64', 'arm64-v8a'), ('arm', 'armeabi-v7a')):
        target_dir = os.path.join(args.out, outdir)
        placed = 0
        for wanted in EXTRA_LIBS:
            found = None
            for prefix in pools[abi]:
                for base, dirs, files in os.walk(prefix):
                    for candidate in files:
                        if candidate == wanted or base_name(candidate) == wanted:
                            found = os.path.join(base, candidate)
                            break
                    if found:
                        break
                if found:
                    break
            if not found:
                print(f"  - extra {wanted} [{outdir}] not found")
                continue
            dest = os.path.join(target_dir, wanted)
            shutil.copy2(found, dest)
            patch_elf(dest)
            placed += 1
        print(f"  extra libraries [{outdir}]: {placed}/{len(EXTRA_LIBS)}")

    # python stdlib: one zip per ABI, because lib-dynload holds ABI-specific .so files
    for abi, suffix in (('aarch64', 'arm64'), ('arm', 'arm')):
        for prefix in pools[abi]:
            libdir = os.path.join(prefix, 'lib')
            if not os.path.isdir(libdir):
                continue
            entry = next((e for e in os.listdir(libdir)
                          if e.startswith('python3.') and os.path.isdir(os.path.join(libdir, e))), None)
            if entry is None:
                continue
            os.makedirs(args.assets, exist_ok=True)
            target = os.path.join(args.assets, f'python_stdlib-{suffix}.zip')
            root = os.path.join(libdir, entry)
            patched = 0
            for base, dirs, files in os.walk(root):
                for name in files:
                    if name.endswith('.so') and patch_elf(os.path.join(base, name)):
                        patched += 1
            with zipfile.ZipFile(target, 'w', zipfile.ZIP_DEFLATED) as z:
                for base, dirs, files in os.walk(root):
                    dirs[:] = [d for d in dirs
                               if d not in ('test', 'tests', '__pycache__', 'site-packages')]
                    for name in files:
                        full = os.path.join(base, name)
                        z.write(full, os.path.join('lib', entry, os.path.relpath(full, root)))
            print(f"  python stdlib [{suffix}] -> {target} ({entry}, {patched} modules patched)")
            break

    shutil.rmtree(work, ignore_errors=True)
    print("done")


if __name__ == '__main__':
    main()
