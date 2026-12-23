# Google sign-in + user storage (Supabase)

Everything that needs an account - cloud backup, publishing to the store, premium - goes through
Supabase Auth. The editor and the local server never need an account.

## 1. Create the Supabase project

1. supabase.com -> New project. Note the **Project URL** (`https://<ref>.supabase.co`).
2. Settings -> API: copy the **anon public** key.
3. SQL editor -> paste `supabase/schema.sql` -> Run. This creates `profiles`, `backups`,
   `store_projects`, the storage buckets (`backups` private, `store` public) and the RLS policies.

## 2. Google Cloud Console

1. console.cloud.google.com -> new project (or pick one).
2. APIs & Services -> OAuth consent screen: **External**, app name `PocketWeb IDE`, support email,
   developer email. Scopes: `email`, `profile`. Save.
3. Credentials -> Create credentials -> OAuth client ID -> **Web application**
   - Name: `PocketWeb IDE (Supabase)`
   - Authorized redirect URI: `https://<ref>.supabase.co/auth/v1/callback`
   - Copy the **Client ID** and **Client secret**.
4. (Optional, only if you later use the native Google SDK) also create an **Android** client with
   package `com.nj.pocketweb` and your release SHA-1.

## 3. Turn on the provider in Supabase

1. Authentication -> Providers -> **Google**: enable, paste Client ID + secret, Save.
2. Authentication -> URL Configuration:
   - Site URL: your site (e.g. `https://pocketweb.netlify.app`)
   - Redirect URLs: add `pocketweb://auth-callback` and your site URL.
3. Authentication -> Settings: keep "Enable email provider" on if you also want email sign-in later.

## 4. Fill the two values in the app

`app/src/main/java/com/nj/pocketweb/cloud/SupabaseConfig.java`

```java
public static final String URL = "https://<ref>.supabase.co";
public static final String ANON_KEY = "<anon public key>";
```

The anon key is meant to be public; row level security is what protects the data. Never put the
**service_role** key in the app.

## 5. What is already wired in the app

- `cloud/SupabaseAuth`: opens `https://<ref>.supabase.co/auth/v1/authorize?provider=google&redirect_to=pocketweb://auth-callback`
  in a Custom Tab, and handles the redirect back into the app (`pocketweb://auth-callback`).
- `cloud/Session`: keeps the access token, refresh token, user id and email in app-private storage.
- `cloud/SupabaseStorage`: uploads a project zip to the `backups` bucket at `<user_id>/<project>.zip`
  and downloads it again.
- Account screen -> **Google** button starts the flow; the project screen -> ⋮ -> **Back up to cloud**
  uploads a zip.
- Store, publishing and premium are behind `AuthGate.requireSignIn`.

## 6. Test it

1. Install the build, open Account -> Google -> pick your account.
2. Back in the app the account screen shows the email.
3. Project -> ⋮ -> Back up to cloud. Check Storage -> backups in Supabase: a folder named with your
   user id, containing the zip.
4. Sign out and try "Back up to cloud" again: it should ask you to sign in.

## 7. Notes

- Tokens expire after an hour; call `/auth/v1/token?grant_type=refresh_token` with the refresh token
  (the hook for this is in `Session`/`SupabaseAuth` - add it when you need long sessions).
- Deleting the account: `auth.admin.deleteUser` from a server, or a SQL function; the schema cascades
  profiles, backups rows and store rows.
