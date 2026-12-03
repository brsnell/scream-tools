# PhotonLib (PhotonVision)

Last checked: 2026-12-03 · Covers seasons up to: 2026

PhotonLib 2025 hands every new camera result to the code once, so no frame is missed or read twice.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `call getLatestResult` | org.photonvision | 2025 | — | `getAllUnreadResults()`, handling each result in the list |

## Sources

Checked 2026-12-03 against the PhotonLib source: `PhotonCamera.getLatestResult()` is marked
`@Deprecated` from `v2025.0.1` (not in `v2024.3.1`); the
[Javadoc](https://javadocs.photonvision.org/release/org/photonvision/PhotonCamera.html) says
`getAllUnreadResults()` replaces it because the old method can miss results or return duplicates.

- `getAllUnreadResults()` empties a queue of up to 20 results: call it once per loop.
