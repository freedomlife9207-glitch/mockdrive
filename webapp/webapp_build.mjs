// Run from the project folder:  node --experimental-strip-types webapp/webapp_build.mjs
import { TELL, SHOW, V } from "../data/questions.ts";
import { CENTRES, POSTCODES } from "../data/centres.ts";
import fs from "fs";
const here = new URL(".", import.meta.url).pathname, root = here + "../";
const man = JSON.parse(fs.readFileSync(root+"audio/manifest.json","utf8"));
const clips = {}; for (const [t,f] of Object.entries(man)) clips[t] = "data:audio/mpeg;base64," + fs.readFileSync(root+"audio/"+f).toString("base64");
let s = fs.readFileSync(here+"src.html","utf8");
const rep = (k,v) => { if(!s.includes(k)) throw new Error("missing "+k); s = s.split(k).join(v); };
rep("/*CLIPS*/", "const CLIPS="+JSON.stringify(clips)+";");
rep("/*CENTRES*/", "const CENTRES="+JSON.stringify(CENTRES.map(c=>({n:c.name,r:c.region})))+";const CENTRE_PC="+JSON.stringify(POSTCODES)+";");
rep("/*BUILTIN*/", "const BUILTIN="+fs.readFileSync(root+"data/builtin_edinburgh.json","utf8")+";");
rep("/*TELL*/", JSON.stringify(TELL)); rep("/*SHOW*/", JSON.stringify(SHOW)); rep("/*V*/", JSON.stringify({...V, pp:"Please pull up on the left, behind a parked car, at a safe place. I'd like you to parallel park behind it, within about two car lengths. Take as much time as you need.", ppdone:"Thank you. When you're ready, move off and follow the map.", ppskip:"That's fine. Please carry on following the map, and I'll ask you again shortly."}));
fs.mkdirSync(root+"site",{recursive:true});
fs.writeFileSync(root+"site/index.html", s);
console.log("bytes", s.length);
