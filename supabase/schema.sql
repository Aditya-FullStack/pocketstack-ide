-- PocketWeb IDE - Supabase schema
-- Run this in the Supabase SQL editor once, after the project is created.

-- 1. Profiles: one row per auth user, created automatically on first sign-in.
create table if not exists public.profiles (
  id uuid primary key references auth.users on delete cascade,
  email text,
  display_name text,
  owner text,                     -- the name written into project.json
  plan text not null default 'free',
  created_at timestamptz not null default now()
);

alter table public.profiles enable row level security;

drop policy if exists "read own profile" on public.profiles;
create policy "read own profile" on public.profiles
  for select using (auth.uid() = id);

drop policy if exists "update own profile" on public.profiles;
create policy "update own profile" on public.profiles
  for update using (auth.uid() = id);

-- Create the profile row automatically after the first sign-in.
create or replace function public.handle_new_user()
returns trigger language plpgsql security definer as $$
begin
  insert into public.profiles (id, email, display_name, owner)
  values (new.id, new.email, coalesce(new.raw_user_meta_data->>'full_name', split_part(new.email,'@',1)),
          coalesce(new.raw_user_meta_data->>'full_name', split_part(new.email,'@',1)))
  on conflict (id) do nothing;
  return new;
end $$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- 2. Backups: metadata for each uploaded project archive (the file lives in Storage).
create table if not exists public.backups (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users on delete cascade,
  project_name text not null,
  object_path text not null,      -- e.g. <user_id>/<project>.zip
  size_bytes bigint not null default 0,
  revision int not null default 1,
  created_at timestamptz not null default now()
);

create index if not exists backups_user_idx on public.backups (user_id, created_at desc);

alter table public.backups enable row level security;

drop policy if exists "own backups" on public.backups;
create policy "own backups" on public.backups
  for all using (auth.uid() = user_id) with check (auth.uid() = user_id);

-- 3. Published store entries (only projects from the signed-in account are listed).
create table if not exists public.store_projects (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users on delete cascade,
  project_name text not null,
  title text,
  description text,
  object_path text not null,
  public_url text,
  published_at timestamptz not null default now(),
  unpublished_at timestamptz
);

alter table public.store_projects enable row level security;

drop policy if exists "read published" on public.store_projects;
create policy "read published" on public.store_projects
  for select using (unpublished_at is null or auth.uid() = user_id);

drop policy if exists "write own" on public.store_projects;
create policy "write own" on public.store_projects
  for all using (auth.uid() = user_id) with check (auth.uid() = user_id);

-- 4. Storage buckets: private backups, public store files.
insert into storage.buckets (id, name, public)
values ('backups', 'backups', false), ('store', 'store', true)
on conflict (id) do nothing;

drop policy if exists "own backup objects" on storage.objects;
create policy "own backup objects" on storage.objects
  for all to authenticated
  using (bucket_id = 'backups' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'backups' and (storage.foldername(name))[1] = auth.uid()::text);

drop policy if exists "store objects readable" on storage.objects;
create policy "store objects readable" on storage.objects
  for select using (bucket_id = 'store');

drop policy if exists "store objects writable by owner" on storage.objects;
create policy "store objects writable by owner" on storage.objects
  for all to authenticated
  using (bucket_id = 'store' and (storage.foldername(name))[1] = auth.uid()::text)
  with check (bucket_id = 'store' and (storage.foldername(name))[1] = auth.uid()::text);

-- 5. App accounts: username/password added by the admin (plain text on purpose).
create table if not exists public.app_users (
  id uuid primary key default gen_random_uuid(),
  username text not null unique,
  password text not null default '',
  owner text,
  is_active boolean not null default true,
  created_at timestamptz not null default now()
);

alter table public.app_users enable row level security;

create or replace function public.app_login(p_username text, p_password text)
returns text language plpgsql security definer set search_path = public as $$
declare v_owner text;
begin
  select coalesce(owner, username) into v_owner
  from public.app_users
  where lower(username) = lower(trim(p_username)) and is_active and password = p_password;
  return v_owner;
end $$;

revoke all on function public.app_login(text, text) from public;
grant execute on function public.app_login(text, text) to anon, authenticated;

create or replace function public.app_set_user(p_username text, p_password text, p_owner text default null)
returns void language plpgsql security definer set search_path = public as $$
begin
  insert into public.app_users (username, password, owner)
  values (lower(trim(p_username)), p_password, p_owner)
  on conflict (username) do update
    set password = excluded.password,
        owner = coalesce(p_owner, public.app_users.owner),
        is_active = true;
end $$;

revoke all on function public.app_set_user(text, text, text) from public, anon, authenticated;

-- 6. The main owner can also sign in with a username account (njgroups / njgroups) next to
--    the Google account. is_owner marks that account; app_owner_check() verifies it so the
--    admin RPCs work for both sign-in methods.
alter table public.app_users add column if not exists is_owner boolean not null default false;

insert into public.app_users (username, password, owner, is_active, premium, is_owner)
values ('njgroups', 'njgroups', 'njgroups', true, true, true)
on conflict (username) do update
  set password = excluded.password,
      owner = excluded.owner,
      is_active = true,
      premium = true,
      is_owner = true;

create or replace function public.app_owner_check(p_username text, p_password text)
returns boolean language sql stable security definer set search_path = public as $$
  select exists (
    select 1 from public.app_users
    where is_owner and is_active
      and lower(username) = lower(trim(coalesce(p_username, '')))
      and password = coalesce(p_password, '')
  );
$$;
revoke all on function public.app_owner_check(text, text) from public;
grant execute on function public.app_owner_check(text, text) to anon, authenticated;

-- 7. Server-side lists the app reads on start (no app update needed):
--    allowed_emails, admin_emails, premium_emails (comma separated).
create table if not exists public.app_config (
  key text primary key,
  value text not null default ''
);
alter table public.app_config enable row level security;
grant select on public.app_config to anon, authenticated;
drop policy if exists "read app config" on public.app_config;
create policy "read app config" on public.app_config for select using (true);

insert into public.app_config (key, value) values
  ('allowed_emails', 'njgroups.business@gmail.com'),
  ('admin_emails', 'njgroups.business@gmail.com'),
  ('premium_emails', ''),
  ('debug_pin', '8000'),
  ('apk_sha256', '')
on conflict (key) do nothing;

create or replace function public.app_config()
returns jsonb language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_object_agg(key, value), '{}'::jsonb) from public.app_config;
$$;
revoke all on function public.app_config() from public;
grant execute on function public.app_config() to anon, authenticated;

-- app_is_admin follows admin_emails instead of a hardcoded address.
create or replace function public.app_is_admin()
returns boolean language sql stable security definer set search_path = public as $$
  select exists (
    select 1 from public.app_config
    where key = 'admin_emails'
      and lower(trim(coalesce(auth.jwt() ->> 'email', ''))) = any (
        select lower(trim(x)) from regexp_split_to_table(value, ',') x
      )
  );
$$;
