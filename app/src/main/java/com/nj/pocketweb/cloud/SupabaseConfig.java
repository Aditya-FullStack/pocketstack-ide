package com.nj.pocketweb.cloud;

/**
 * Fill these two values from your Supabase project (Settings -> API) after creating it.
 * The anon key is public by design; row level security is what protects the data.
 */
public final class SupabaseConfig {

    /** e.g. https://abcdefghijklm.supabase.co  (no trailing slash) */
    public static final String URL = "https://pwejlaogerclxkbpszag.supabase.co";

    /** Settings -> API -> Project API keys -> anon public */
    public static final String ANON_KEY = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InB3ZWpsYW9nZXJjbHhrYnBzemFnIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTgwMzUxMzYsImV4cCI6MjExMzYxMTEzNn0.Hv9m0CSUgAJuTzO-gGE-JQnpK8AS8OmV05YLBxqE2c8";

    /** Deep link the OAuth flow comes back to; must be listed in Supabase redirect URLs. */
    public static final String REDIRECT = "pocketweb://auth-callback";

    public static boolean isConfigured() {
        return !URL.contains("YOUR-PROJECT-REF") && !ANON_KEY.contains("YOUR-ANON-KEY");
    }

    private SupabaseConfig() {
    }
}
