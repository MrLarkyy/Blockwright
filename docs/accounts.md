# Microsoft accounts

The launcher can start a client with a Microsoft account (`dev.blockwright.launcher.account`). Offline stays the
default; nothing here runs unless an account is requested.

## Sign-in

Device-code flow: `Accounts.login(clientId, prompt)` asks Microsoft for a code, hands the user code and the
verification address (https only) to `prompt`, and polls until the user approves, declines or the code expires. The
chain then continues with Xbox Live, XSTS, `login_with_xbox`, the ownership check (`/entitlements/mcstore`) and the
profile. Accounts without an Xbox account, child accounts, and accounts that do not own the game get a plain message.

Blockwright ships no Microsoft client id. Register your own application (public client, device-code flow enabled)
and pass its id; it is stored in the account index.

Only the four service hosts (`login.microsoftonline.com`, `user.auth.xboxlive.com`, `xsts.auth.xboxlive.com`,
`api.minecraftservices.com`) are contacted. Redirects are not followed, answers are size-limited, requests time out.
Error messages carry only an OAuth error code or an XErr number, never a response body or a token.

## What is stored where

| data | place |
|---|---|
| refresh token | the OS secret store, key `blockwright/msa/<uuid>` |
| uuid, name, client id | `accounts.json` in the user config directory (`%APPDATA%\blockwright`, `~/Library/Application Support/blockwright`, `$XDG_CONFIG_HOME` or `~/.config/blockwright`), written atomically, owner-only on POSIX |
| access tokens | memory only, reused until 5 minutes before expiry |

Secret stores: Windows Credential Manager (FFM calls to advapi32), macOS Keychain (`security -i`, the secret on
stdin), Linux Secret Service (`secret-tool`, the secret on stdin). There is no plaintext fallback: without a store,
signing in fails with a message and writes nothing. Listing accounts still works.

The rotated refresh token is stored before the new access token is used; a per-account lock makes concurrent
`access` calls refresh once.

## Use and removal

`Accounts.access(ref)` returns an `OnlineAccess` (uuid, token as `Secret`); `ref` is a name or uuid. `Accounts.remove(ref)`
deletes the stored secret and the index entry. A revoked or expired sign-in reports "sign in again".

The token reaches the client only through `BLOCKWRIGHT_ACCESS_TOKEN` (see `docs/client-launch.md`). `Secret` and
`OnlineAccess` print `***` / the uuid only.
