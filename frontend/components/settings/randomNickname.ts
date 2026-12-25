const adjectives = [
  "Swift",
  "Brave",
  "Clever",
  "Fierce",
  "Tiny",
  "Giant",
  "Happy",
  "Wild",
  "Cunning",
  "Lazy",
];

const dinos = [
  "T-Rex",
  "Velociraptor",
  "Triceratops",
  "Stegosaurus",
  "Spinosaurus",
  "Brachiosaurus",
  "Pachycephalosaurus",
  "Ankylosaurus",
];

function pick(words: string[]) {
  return words[Math.floor(Math.random() * words.length)];
}

/** For example "BraveTriceratops4711". */
export function randomNickname() {
  const number = Math.floor(1000 + Math.random() * 9000);
  return `${pick(adjectives)}${pick(dinos)}${number}`;
}
