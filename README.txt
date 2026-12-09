MockDrive project files. Attach this zip to a new Claude chat to continue building.
Current version: 0.9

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
                           python3 tools/extract.py Edinburgh.osm.pbf all.json
                           node tools/plan.mjs webapp/src.html all.json builtin.json
                           node tools/bg.mjs all.json builtin.json data/builtin_edinburgh.json

Map data: Edinburgh extract from BBBike (OpenStreetMap, Dec 2026). Covers lon -3.58 to -2.77, lat 55.70 to 56.10.
Built-in centres use no outside map servers. Other centres still download roads online (Overpass) until their data is built in.

Build: node --experimental-strip-types webapp/webapp_build.mjs  -> site/index.html
       copy site/index.html to apk/assets/index.html, then aapt (-J gen for R.java) / javac / dalvik-exchange / zipalign / apksigner.
The APK loads the page from its assets at https://app.mockdrive.local/index.html.
