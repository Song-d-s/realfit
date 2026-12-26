# Security policy

The main branch is the development line. There is no supported stable release yet. Do not use debug builds for sensitive long-term records. Debuggable builds allow inspection from an authorized debugging host. Room uses app-private storage without an extra database passphrase.

Use [private vulnerability reporting](https://github.com/saftman/realfit/security/advisories/new) for suspected security issues. If unavailable, open an issue asking only for a private contact channel. Do not post exploit details publicly.

Include the affected commit, Android version, impact and minimal steps using synthetic inputs. Never send a real token, credential, account identifier, device address, database, route, HCI capture or full system report. Revoke exposed credentials through the issuing service.

Maintainers should acknowledge privately, assess affected builds and coordinate a fix and disclosure. No response-time guarantee is implied.
