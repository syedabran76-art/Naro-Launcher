# Microsoft authentication

Implemented in `launcher/accounts/MicrosoftAuth.kt` using the OAuth2 **device code** flow, so no redirect URI or embedded browser is needed:

`devicecode` -> poll `token` -> Xbox Live `user/authenticate` -> `xsts/authorize` (RP `rp://api.minecraftservices.com/`) -> `login_with_xbox` -> `minecraft/profile`.

Refresh tokens and Minecraft access tokens are stored encrypted (AES-256-GCM, Android Keystore key) in `SecureStore`, never in Room or logs. Offline profiles use `access_token = "0"` and user type `legacy`.

## What you must provide (cannot be done for you)
1. Register an application in Microsoft Entra ID (personal accounts supported). Under *Authentication*, enable **Allow public client flows**.
2. Mojang gates the Minecraft API per application id. Request approval for your app id via Mojang's published application-review process; until approved, `login_with_xbox` can return 403.
3. Supply the client id at build time: `NARO_MS_CLIENT_ID` as a GitHub Actions secret, a Gradle property, or `local.properties`.

With no client id, the Profiles screen says so and every Microsoft call fails with `Blocked(NO_MS_CLIENT_ID)`.

Not verified: no credentials were available, so the flow has never run against live servers. Skin upload and cape activation (`launcher/customization/MinecraftServices.kt`) are in the same state.
