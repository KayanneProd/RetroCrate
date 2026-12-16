// Sample catalog for mockups. Art comes from libretro-thumbnails, the same source the app uses.
const BASE = "https://raw.githubusercontent.com/libretro-thumbnails";
const REPO = {
  SNES: "Nintendo_-_Super_Nintendo_Entertainment_System", N64: "Nintendo_-_Nintendo_64",
  PS1: "Sony_-_PlayStation", GBA: "Nintendo_-_Game_Boy_Advance",
  GEN: "Sega_-_Mega_Drive_-_Genesis", PS2: "Sony_-_PlayStation_2",
};
const PLAT = { // short label, accent var, display name
  SNES: ["SNES", "--snes", "Super Nintendo"], N64: ["N64", "--n64", "Nintendo 64"],
  PS1: ["PS1", "--ps1", "PlayStation"], GBA: ["GBA", "--gba", "Game Boy Advance"],
  GEN: ["GEN", "--gen", "Sega Genesis"], PS2: ["PS2", "--ps2", "PlayStation 2"],
};
// ratio = box art width / height (real art aspect: shelves keep each box's true shape)
const G = {
  chrono:    { t: "Chrono Trigger", p: "SNES", f: "Chrono Trigger (USA)", y: 1995, g: "RPG", d: "Square", r: 1.41, amb: "190,40,40" },
  smetroid:  { t: "Super Metroid", p: "SNES", f: "Super Metroid (Japan, USA) (En,Ja)", y: 1994, g: "Action", d: "Nintendo R&D1", r: 1.43, amb: "200,60,60" },
  alttp:     { t: "The Legend of Zelda: A Link to the Past", p: "SNES", f: "Legend of Zelda, The - A Link to the Past (USA)", y: 1992, g: "Adventure", d: "Nintendo EAD", r: 1.43, amb: "208,40,30" },
  earthbound:{ t: "EarthBound", p: "SNES", f: "EarthBound (USA)", y: 1995, g: "RPG", d: "Ape / HAL", r: 1.37, amb: "240,200,80" },
  dkc:       { t: "Donkey Kong Country", p: "SNES", f: "Donkey Kong Country (USA)", y: 1994, g: "Platformer", d: "Rare", r: 1.43, amb: "240,90,50" },
  smw:       { t: "Super Mario World", p: "SNES", f: "Super Mario World (USA)", y: 1990, g: "Platformer", d: "Nintendo EAD", r: 1.43, amb: "60,120,190" },
  oot:       { t: "The Legend of Zelda: Ocarina of Time", p: "N64", f: "Legend of Zelda, The - Ocarina of Time (USA)", y: 1998, g: "Adventure", d: "Nintendo EAD", r: 1.43, amb: "220,40,60" },
  sm64:      { t: "Super Mario 64", p: "N64", f: "Super Mario 64 (USA)", y: 1996, g: "Platformer", d: "Nintendo EAD", r: 1.43, amb: "230,40,60" },
  goldeneye: { t: "GoldenEye 007", p: "N64", f: "GoldenEye 007 (USA)", y: 1997, g: "Shooter", d: "Rare", r: 1.43, amb: "230,40,60" },
  sotn:      { t: "Castlevania: Symphony of the Night", p: "PS1", f: "Castlevania - Symphony of the Night (USA)", y: 1997, g: "Action", d: "Konami", r: 1.0, amb: "90,40,170" },
  crash:     { t: "Crash Bandicoot", p: "PS1", f: "Crash Bandicoot (USA)", y: 1996, g: "Platformer", d: "Naughty Dog", r: 1.0, amb: "240,200,30" },
  fusion:    { t: "Metroid Fusion", p: "GBA", f: "Metroid Fusion (USA)", y: 2002, g: "Action", d: "Nintendo R&D1", r: 1.0, amb: "40,140,140" },
  emerald:   { t: "Pokémon Emerald", p: "GBA", f: "Pokemon - Emerald Version (USA, Europe)", y: 2004, g: "RPG", d: "Game Freak", r: 1.0, amb: "30,180,90" },
  sonic2:    { t: "Sonic the Hedgehog 2", p: "GEN", f: "Sonic The Hedgehog 2 (World)", y: 1992, g: "Platformer", d: "Sonic Team", r: 0.71, amb: "30,90,200" },
  sor2:      { t: "Streets of Rage 2", p: "GEN", f: "Streets of Rage 2 (USA)", y: 1992, g: "Beat 'em up", d: "Sega", r: 0.72, amb: "170,90,50" },
  sotc:      { t: "Shadow of the Colossus", p: "PS2", f: "Shadow of the Colossus (USA)", y: 2005, g: "Adventure", d: "Team Ico", r: 0.71, amb: "120,90,80" },
};
const art = (k, kind = "Named_Boxarts") =>
  `${BASE}/${REPO[G[k].p]}/master/${kind}/${encodeURIComponent(G[k].f + ".png")}`;
const snap = k => art(k, "Named_Snaps");
const title = k => art(k, "Named_Titles");

const ICON = {
  check: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>',
  down: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4v11m0 0l-4.5-4.5M12 15l4.5-4.5M5 19.5h14"/></svg>',
  heart: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linejoin="round"><path d="M12 20s-7.5-4.6-7.5-10.2A4.3 4.3 0 0112 7.3a4.3 4.3 0 017.5 2.5C19.5 15.4 12 20 12 20z"/></svg>',
  heartFill: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 20s-7.5-4.6-7.5-10.2A4.3 4.3 0 0112 7.3a4.3 4.3 0 017.5 2.5C19.5 15.4 12 20 12 20z"/></svg>',
  info: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><circle cx="12" cy="12" r="8.5"/><path d="M12 11v5.5M12 7.8v.1"/></svg>',
  stop: '<svg viewBox="0 0 24 24" fill="currentColor"><rect x="6.5" y="6.5" width="11" height="11" rx="2.5"/></svg>',
  folder: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linejoin="round"><path d="M3.5 7.5a2 2 0 012-2h4l2 2h7a2 2 0 012 2v7.5a2 2 0 01-2 2h-13a2 2 0 01-2-2z"/></svg>',
  sort: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round"><path d="M4 7h16M7 12h10M10 17h4"/></svg>',
  shield: '<svg viewBox="0 0 24 24" fill="currentColor"><path d="M12 2.8l7.5 3v5.6c0 4.7-3.2 8.6-7.5 9.8-4.3-1.2-7.5-5.1-7.5-9.8V5.8z"/><path d="M8.5 12.2l2.4 2.4 4.6-4.8" stroke="#0A0C10" stroke-width="2.2" fill="none" stroke-linecap="round" stroke-linejoin="round"/></svg>',
};

// Shelf capsule: fixed height, width follows the box's real shape.
function cap(k, { h = 150, focus = false, owned = false, label = false, wish = false } = {}) {
  const g = G[k], w = Math.round(h * g.r), [short, accent] = PLAT[g.p];
  const inner = `<img class="art" src="${art(k)}" alt="${g.t} box art">
    <span class="plat" style="--c:var(${accent})">${short}</span>
    ${owned ? `<span class="badge" aria-label="On device">${ICON.check}</span>` : ""}
    ${wish ? `<span class="badge" style="background:#242B36;color:#FF7A9A" aria-label="Wishlisted">${ICON.heartFill}</span>` : ""}`;
  return `<div class="cap ${focus ? "focus" : ""}" style="width:${w}px;height:${h}px;--ambient:${g.amb}">
    ${focus ? `<div class="clip">${inner}</div>` : inner}
    ${focus && label ? `<div class="cap-label" style="width:${Math.max(w + 40, 150)}px;left:${Math.min(-20, (w - 150) / 2)}px">${g.t}<small>${PLAT[g.p][2]} · ${g.y}</small></div>` : ""}
  </div>`;
}

function topbar(active) {
  const tabs = ["Home", "Library", "Search", "Settings"]
    .map(t => `<div class="tab ${t === active ? "on" : ""}">${t}</div>`).join("");
  return `<header class="topbar">
    <div class="mark"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="2.5" y="5" width="19" height="15" rx="3" fill="#66C0F4"/><rect x="2.5" y="5" width="19" height="5" rx="2" fill="#A8DCFA"/><rect x="9" y="12.5" width="6" height="3" rx="1.5" fill="#0A0C10"/></svg>RETROCRATE</div>
    <span class="shoulder">L1</span>${tabs}<span class="shoulder">R1</span>
    <div class="spacer"></div>
    <div class="dl-pill"><span class="ring" style="--p:62"></span>Shadow of the Colossus · 62%</div>
    <div class="clock">9:41</div>
  </header>`;
}
function hints(list) {
  return `<footer class="hints">${list.map(([b, t]) => `<span><span class="btn-glyph">${b}</span>${t}</span>`).join("")}</footer>`;
}
