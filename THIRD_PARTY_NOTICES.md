# Third-party notices

Blue is distributed under GNU General Public License version 3.0. The complete license text is in `LICENSE`.

## GPL-3.0 components

- **InnerTubeX** — MetrolistGroup, pinned to commit `1956379e0a4518760b667e673e5ab60460314842`; source: https://github.com/MetrolistGroup/innertubex
- **zemer-cipher** — ZemerTeam, Android `library` module pinned to commit `f1c3e62b2d9ed1bb5017278a9e249891b0dbac70`; source: https://github.com/ZemerTeam/zemer-cipher

Blue uses zemer-cipher's public `PoTokenGenerator` API as the host implementation of InnerTubeX's `TokenProvider` interface. Blue does not vendor or modify the upstream library source.

The transitive dependencies retain their own licenses and copyright notices. See their respective upstream distributions for the complete notices.
