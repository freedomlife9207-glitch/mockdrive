MockDrive project files. Attach this zip to a new Claude chat to continue building.
Current version: 0.10

webapp/src.html          - the whole app (map engine, routing, driver + supervisor screens)
webapp/webapp_build.mjs  - builds site/index.html (injects voice clips, centres, questions, built-in Edinburgh data)
data/                    - test centres, show me / tell me questions,
                           builtin_edinburgh.json = roads, 10 routes, car parks, parallel park spots,
                           parks and water for Edinburgh (Currie) and Edinburgh (Musselburgh)
audio/                   - recorded examiner voice clips + manifest.json
apk/                     - Android wrapper (Java), icon, manifest
                           The signing key (mockdrive.keystore) is kept separately, not in this repository.
                           Put it in apk/ to build. Updates must be signed with the same key.
tools/                   - how the built-in data was made from an OpenStreetMap .osm.pbf extract:
                           python3 tools/extract.py Edinburgh.osm.pbf all.json   (roads, supermarkets, car park sizes,
                                marked bays, traffic lights, crossings, STOP signs, schools, parks, water)
                           node tools/plan.mjs webapp/src.html all.json builtin.json
                           node tools/bg.mjs all.json builtin.json data/builtin_edinburgh.json

Map data: Edinburgh extract from BBBike (OpenStreetMap, Dec 2026). Covers lon -3.58 to -2.77, lat 55.70 to 56.10.
Built-in centres use no outside map servers. Other centres still download roads online (Overpass) until their data is built in.

Build: node --experimental-strip-types webapp/webapp_build.mjs  -> site/index.html
       copy site/index.html to apk/assets/index.html, then aapt (-J gen for R.java) / javac / dalvik-exchange / zipalign / apksigner.
The APK loads the page from its assets at https://app.mockdrive.local/index.html.

v0.10 (Dec 2026)
- Marking follows the real driving test report (DL25): every item and sub-item, minor tally / S / D, ETA.
- Wrong tell me or show me not done = 1 minor. Eyesight check before the test.
- Same minor 3 times: supervisor is asked to upgrade to serious (or automatic / off).
- Manoeuvres and the controlled stop are marked for control and observation.
- Car parks: only large supermarkets with big car parks; "no marked bays" button swaps a car park.
- Routes prefer traffic lights, pedestrian crossings and schools; app checks STOP signs and school-time speed.
- Clearer audio: levelled clips, chime before each instruction, "repeat last instruction" button.
