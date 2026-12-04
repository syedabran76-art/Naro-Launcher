# Offline skins and capes: design (NOT implemented)

Today offline skins/capes are a **local library with a flat preview only**. They do not appear in-game. No 3D preview exists yet.

Planned legitimate approach: run a small loopback Yggdrasil-compatible server inside the app and start the game with the `authlib-injector` Java agent (`-javaagent:authlib-injector.jar=http://127.0.0.1:<port>`), so the client fetches profile textures from it. The server must serve signed texture properties with its own RSA key and publish the public key in its metadata.

Inspected: authlib-injector `v1.2.8` (2026-07-11), jar SHA-256 `9c7f4343e6c82034958ffb48c14a2cb0c85928be7283103ce17da00c6d5a7b10`. **Its licence was not verified** (the licence file could not be fetched); confirm it is compatible with GPL-3.0 before bundling. Not tested on any device. This only helps clients that load the agent; it never makes custom cosmetics visible to other players on servers that use official authentication.
