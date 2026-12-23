package com.nj.pocketweb.cloud;

/**
 * Fill these two values from your Supabase project (Settings -> API) after creating it.
 * The anon key is public by design; row level security is what protects the data.
 */
public final class SupabaseConfig {

    /** e.g. https://abcdefghijklm.supabase.co  (no trailing slash) */
    public static final String URL = "https://YOUR-PROJECT-REF.supabase.co";

    /** Settings -> API -> Project API keys -> anon public */
    public static final String ANON_KEY = "YOUR-ANON-KEY";

    /** Deep link the OAuth flow comes back to; must be listed in Supabase redirect URLs. */
    public static final String REDIRECT = "pocketweb://auth-callback";

    public static boolean isConfigured() {
        return !URL.contains("YOUR-PROJECT-REF") && !ANON_KEY.contains("YOUR-ANON-KEY");
    }

    private SupabaseConfig() {
    }
}
