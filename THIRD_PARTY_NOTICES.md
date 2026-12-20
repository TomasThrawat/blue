# Third-party notices

## Metrolist Android PO-token implementation

The following Android BotGuard / WebPage PO-token provider components are adapted from **Metrolist** by MetrolistGroup, licensed under GNU GPL version 3.0:

- `AndroidTokenProvider.kt`
- `RemotePoTokenMinter.kt`
- `PoTokenService.kt`
- `BotGuardPoTokenMinter.kt`

Upstream: https://github.com/MetrolistGroup/Metrolist
Blue adapts package names, logging and the application OkHttp client. These files remain under GPL-3.0; see the repository `LICENSE`.

The account parsing and account-selection helpers `YouTubeAccountParser.kt` and `AccountSelection.kt` are also adapted from MetrolistGroup/Metrolist under GPL-3.0.

## Metrolist search-result parsing

Blue's search-result section traversal and continuation handling are adapted from Metrolist's `YouTubeSearchParser` and `YouTubeSearchOperations` under GPL-3.0. Upstream: https://github.com/MetrolistGroup/Metrolist. See `LICENSE` for the applicable license terms.
