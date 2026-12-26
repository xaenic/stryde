# Enable Stryde Cloud

Stryde hides cloud and social features until it finds a valid configuration. Users can continue to log activity offline without an account. This setup requires a Supabase project you control and access to the public Stryde GitHub releases.

1. Create a free [Supabase project](https://supabase.com/dashboard/new). Keep the database password private.
2. In **SQL Editor**, open a new query, paste the complete [schema.sql](schema.sql), and run it once on the fresh project. Keep `public` exposed in **Integrations → Data API** and leave `stryde_private` unexposed. The script grants access to the authenticated role and applies row-level security. Review the project's database Security Advisor after installation.
3. In **Authentication → Sign In / Providers → Email**, enable Email and allow new users to sign up. Leave anonymous sign-ins disabled. Under **Authentication → Email Templates**, edit both **Confirm sign up** and **Magic link or OTP**. Put the following in each message body and save. Stryde uses the code entered in the app.

   ```html
   <p>Your Stryde sign-in code is <strong>{{ .Token }}</strong>.</p>
   ```

   Configure [custom SMTP](https://supabase.com/docs/guides/auth/auth-smtp) before enabling the feature for public users. Supabase's built-in sender is intended for project team testing and restricts recipients and volume.

4. In **Project Settings → API Keys** (or the **Connect** dialog), copy the project URL and the **publishable** key. The legacy **anon** key also works. The GitHub asset is public, so keep database credentials, the secret key and the legacy `service_role` key out of it. Save a UTF-8 file named `config.json` with your values.

   ```json
   {
     "supabaseUrl": "https://your-project-ref.supabase.co",
     "supabaseAnonKey": "sb_publishable_REPLACE_ME"
   }
   ```

   Use the official HTTPS project URL as shown in the dashboard. For a private test build, the Gradle properties `stryde.supabaseUrl` and `stryde.supabaseAnonKey` supply the fallback values.

5. Attach `config.json` to the latest published [Stryde release](https://github.com/xaenic/stryde/releases/latest). An existing release can be edited to add or replace the asset. Verify that [the config download](https://github.com/xaenic/stryde/releases/latest/download/config.json) returns the JSON while signed out of GitHub. Attach the config to each new latest release to keep the feature enabled. To disable configured builds remotely, publish a config containing `{"enabled":false}`.
6. Open **Settings** in Stryde while online. A successful config check is cached for six hours. Confirm **Cloud & friends** appears, then sign in on two installs with different email addresses, create profiles, exchange a friend request and try a challenge. On a second install of the same account, verify **Sync now** restores the first device's activity. Then delete your test account and verify the local activity is still on the device.

## Optional Google sign-in

1. In the [Google Auth Platform](https://console.cloud.google.com/auth/clients), configure the OAuth consent screen and create a **Web application** OAuth client. Use `https://your-project-ref.supabase.co/auth/v1/callback` as the authorized redirect URI.
2. In Supabase **Authentication → Sign In / Providers → Google**, enable Google and enter that client ID and secret. Keep the secret in Supabase. In **Authentication → URL Configuration**, add `stryde://oauth/callback` to Redirect URLs. Keep other redirect URLs limited to your own apps.
3. Add `"googleEnabled": true` to the release's `config.json`. **Continue with Google** opens the browser and returns to Stryde with an authorization code protected by PKCE. Test the return to Stryde with a Google account authorized by your consent screen.

## What the project stores

Stryde backs up sessions, activity types, per-type goals, the weekly plan and settings. GPS tracks and photo files stay on the phone. The schema reserves a private photo metadata table and the current client leaves it empty. Private session fields such as notes and a manually entered place name are in the account's backup. Friends receive aggregate activity totals and profile fields. The **Share with friends** switch on a session controls whether that session contributes to the next synchronized summaries and challenge progress.

Settings sync per field. Session revisions have independent cross-device IDs. Sync retains delete markers so a second device with an old snapshot cannot bring deleted activities back. **Delete cloud account** removes the Supabase identity and its dependent rows. It preserves the local Room and DataStore data on the phone.

Email delivery and hosted Auth require the project's live settings and should be checked with real test accounts before public rollout.
