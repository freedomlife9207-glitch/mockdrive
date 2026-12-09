// Show me / tell me questions from GOV.UK "Car show me tell me vehicle safety questions".
// Answers are short paraphrases of the official answers.
export const TELL: [string, string][] = [
  ["Tell me how you'd check that the brakes are working before starting a journey.", "Brakes shouldn't feel spongy or slack. Test them as you set off – the car shouldn't pull to one side."],
  ["Tell me where you'd find the information for the recommended tyre pressures and how they should be checked.", "Use the manufacturer's guide and a reliable gauge, check when the tyres are cold, include the spare and refit the valve caps."],
  ["Tell me how you make sure your head restraint is correctly adjusted so it provides the best protection in the event of a crash.", "The rigid part should be at least as high as your eyes or the top of your ears, and as close to the back of your head as is comfortable."],
  ["Tell me how you'd check the tyres to make sure they have sufficient tread depth and that their general condition is safe to use on the road.", "No cuts or bulges, and at least 1.6mm of tread across the central three-quarters of the tyre and around its whole circumference."],
  ["Tell me how you'd check that the headlights and tail lights are working.", "Operate the switch, turning on the ignition if needed, then walk round the car."],
  ["Tell me how you'd know if there was a problem with your anti-lock braking system.", "The ABS warning light comes on."],
  ["Tell me how you'd check the direction indicators are working.", "Operate the switch, turning on the ignition if needed, then walk round the car."],
  ["Tell me how you'd check the brake lights are working on this car.", "Press the brake pedal and use reflections in windows or doors, or ask someone to help."],
  ["Tell me how you'd check the power-assisted steering is working before starting a journey.", "Keep gentle pressure on the wheel while starting the engine, or turn it just after moving off – you should feel slight movement or assistance."],
  ["Tell me how you'd switch on the rear fog light(s) and explain when you'd use it/them.", "Switch them on, check the warning light, and use them when visibility drops below 100 metres."],
  ["Tell me how you switch your headlight from dipped to main beam and explain how you'd know the main beam is on.", "Operate the switch, with the ignition or engine on if needed, and check the main beam warning light."],
  ["Open the bonnet and tell me how you'd check that the engine has sufficient oil.", "Find the dipstick or oil level indicator and check the level is between the minimum and maximum marks."],
  ["Open the bonnet and tell me how you'd check that the engine has sufficient engine coolant.", "Find the high and low marks on the header tank or radiator cap, and explain how to top up to the right level."],
  ["Open the bonnet and tell me how you'd check that you have a safe level of hydraulic brake fluid.", "Find the reservoir and check the level against the high and low marks."],
];

export const SHOW: string[] = [
  "When it's safe to do so, can you show me how you wash and clean the rear windscreen?",
  "When it's safe to do so, can you show me how you wash and clean the front windscreen?",
  "When it's safe to do so, can you show me how you'd switch on your dipped headlights?",
  "When it's safe to do so, can you show me how you'd set the rear demister?",
  "When it's safe to do so, can you show me how you'd operate the horn?",
  "When it's safe to do so, can you show me how you'd demist the front windscreen?",
  "When it's safe to do so, can you show me how you'd open and close the side window?",
];

// Fixed examiner lines (these have recorded voice clips).
export const V = {
  start: "When you're comfortable, please start driving and follow the map.",
  signsB: "Thank you. Please follow the map again.",
  estopA: "Shortly I'll ask you to stop the car, as in an emergency. When I say stop, stop the car as quickly and safely as possible.",
  estopB: "Stop!",
  moveoff: "Thank you. Move off when you're ready, and follow the map.",
  parkR: "Pull into the supermarket car park. I'd like you to reverse bay park into a space of your choice. Take as much time as you need.",
  parkF: "Pull into the supermarket car park. I'd like you to forward bay park into a space of your choice. Take as much time as you need.",
  end: "This is the end of your test. Please park safely and switch off the engine.",
  thanks: "Thank you.",
  parkdone: "Thank you. Please drive out of the car park and follow the map.",
};

export const SIGNS_ROUTES = [3, 5, 8, 10];
export const ESTOP_ROUTES = [2, 6, 9];
export const CATS = ["Mirrors", "Signals", "Speed", "Junctions", "Positioning", "Control", "Observation", "Manoeuvre"];
export const SEV_COL: Record<string, string> = { Minor: "#e0a400", Serious: "#e8710a", Dangerous: "#d93025" };
export const TEST_SECONDS = 40 * 60;
