# Orbit

Open Orbit with the side button or a horizontal app swipe. It follows Pocket Memory in the app pager. Tilt the watch to roll five silver balls around the orange groove. The center shows magnetic heading in degrees; the cream pointer marks magnetic north. Tap Home or use Back to return to the face page.

The accelerometer drives tangential acceleration, friction and ball collisions. Compass direction comes from filtered accelerometer and magnetometer readings with display rotation applied. Compass rotation does not exert force on the balls. Unreliable magnetic readings and a near-vertical watch hide the heading; low accuracy shows a figure-eight calibration instruction. Without a magnetometer, tilt still works.

Sensors and animation run only while Orbit is the settled pager page and the activity is resumed. Ambient mode removes the pager and displays the existing bunnyOS ambient clock. Home uses the existing activity Back handler.

## Verification

On 11 December 2026, on a clean branch from main at 0a51bb8:

- All 73 debug unit tests passed, including five Orbit tests. The debug APK built successfully.
- Full debug lint reported three existing API-level errors in unchanged `face/Chrono.kt` and `compass/CompassScreen.kt`, plus 72 warnings and one hint. No errors were reported in Orbit. These existing errors remain outside this change.
- Orbit tests cover right/down tilt settling, collision separation through the ring seam, frame-rate consistency and all display gravity rotations.
- A dedicated Wear OS emulator showed the balls settling under simulated tilt. Changing the magnetic field changed heading from 0 to 90 degrees and moved the north pointer to the left.
- Inspected the screen at 227 dp and approximately 182 dp across. The pointer and center controls remain separate.
- Checked entry through the app pager, Home through the activity Back handler and sensor removal when leaving the page or sleeping.
- Physical Pixel Watch testing remains required for tilt feel, magnetic accuracy, calibration, battery use and hardware ambient behavior.

## Code review

Review covered the Orbit source files, physics tests and pager integration. The review found a possible north-marker/title overlap and low text contrast. The decorative title was removed, and heading/status/Home use opaque dark text. Unreliable and near-vertical compass headings are hidden. The adapter combines settled-page visibility with activity lifecycle state so offscreen or background pages do not keep sampling sensors. No blocking correctness findings remained after review.

Only Orbit and its page registration are included. Unrelated work in the original checkout is excluded.
