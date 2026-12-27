# PhotonLib (PhotonVision)

Last checked: 2026-12-22 · Covers seasons up to: 2026

PhotonLib 2025 hands every new camera result to the code once, so no frame is missed or read twice.

| Match | Requires import | Deprecated | Removed | Use instead |
| --- | --- | --- | --- | --- |
| `call getLatestResult` | org.photonvision | 2025 | — | `getAllUnreadResults()`, handling each result in the list |
| `call setMultiTagFallbackStrategy` | org.photonvision | 2026 | 2027 | the `estimate...Pose(result)` method for the strategy, such as `estimateCoprocMultiTagPose(...)`, falling back to `estimateLowestAmbiguityPose(...)` |
| `call setPrimaryStrategy` | org.photonvision | 2026 | 2027 | the `estimate...Pose(result)` method for the strategy, such as `estimateCoprocMultiTagPose(...)`, falling back to `estimateLowestAmbiguityPose(...)` |
| `call setReferencePose` | org.photonvision | 2026 | 2027 | `estimateClosestToReferencePose(result, referencePose)` |
| `call setLastPose` | org.photonvision | 2026 | 2027 | `estimateClosestToReferencePose(result, lastPose)` |

## Sources

Checked 2026-12-22 against the PhotonLib source: `PhotonCamera.getLatestResult()` is marked
`@Deprecated` from `v2025.0.1` (not in `v2024.3.1`); the
[Javadoc](https://javadocs.photonvision.org/release/org/photonvision/PhotonCamera.html) says
`getAllUnreadResults()` replaces it because the old method can miss results or return duplicates.

- `getAllUnreadResults()` empties a queue of up to 20 results: call it once per loop.
- `PhotonPoseEstimator`: the constructor that takes a `PoseStrategy`, `update(...)` and the strategy
  setters are `@Deprecated(forRemoval = true, since = "2026")` at `v2026.1.1`, and gone at
  [`v2027.0.0-alpha-2`](https://github.com/PhotonVision/photonvision/tree/v2027.0.0-alpha-2). The scan
  cannot match the constructor by its arguments, and `update` is too common a name, so the review
  should mention those two.
- `getLatestResult()` is still there, still deprecated, in `v2027.0.0-alpha-2` and the `Dev` build of
  2026-12-20.

## Not known yet for 2027

- The newest tagged 2027 release, `v2027.0.0-alpha-2` (2026-05-27), targets WPILib alpha 6. Later
  WPILib versions need the unversioned `Dev` build, and as of 2026-12-22 WPILib's
  [compatibility table](https://github.com/wpilibsuite/SystemcoreTesting#third-party-library-compatibility-by-wpilib-version)
  lists no release for the WPILib beta.
- In the `Dev` build `PhotonPoseEstimator` takes a WPILib `Field` instead of an
  `AprilTagFieldLayout`. No tagged release has this yet.
