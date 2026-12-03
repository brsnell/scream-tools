# PhotonLib (PhotonVision)

Last checked: 2026-12-03 · Covers seasons up to: 2026

PhotonLib 2025 hands every new camera result to the code once, so no frame is missed or read twice.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `call getLatestResult` | org.photonvision | 2025 | — | `getAllUnreadResults()`, handling each result in the list |

## Sources

Checked 2026-12-03 against the
[PhotonCamera Javadoc](https://javadocs.photonvision.org/release/org/photonvision/PhotonCamera.html)
(`getLatestResult()` is deprecated for removal: `getAllUnreadResults()` replaces it, because the old
method can miss results or return duplicates) and the
[2025 MultiTag docs](https://docs.photonvision.org/en/v2025.3.2/docs/apriltag-pipelines/multitag.html),
which use `getAllUnreadResults()`.

- `getAllUnreadResults()` empties a queue of up to 20 results: call it once per loop.
