// JStopwatch front-end. The Java server is the source of truth; the page only
// interpolates the running time between server pushes so the digits move smoothly.
"use strict";

const $ = (id) => document.getElementById(id);
const RING = 2 * Math.PI * 92;

let snap = null;          // last state received from the server
let receivedAt = 0;       // performance.now() when snap arrived
let renderedLaps = "";    // signature of the lap table currently on screen
let lastLogKey = "";

// ---------- formatting ----------
function pad(n, w = 2) { return String(n).padStart(w, "0"); }
function split(ms) {
  ms = Math.max(0, Math.floor(ms));
  const h = Math.floor(ms / 3600000), m = Math.floor(ms / 60000) % 60, s = Math.floor(ms / 1000) % 60;
  return { main: (h ? h + ":" + pad(m) : pad(m)) + ":" + pad(s), frac: "." + pad(ms % 1000, 3) };
}
function fmt(ms) { const p = split(ms); return p.main + p.frac; }

// ---------- dial ticks ----------
(function buildTicks() {
  const g = $("ticks"), ns = "http://www.w3.org/2000/svg";
  for (let i = 0; i < 60; i++) {
    const a = (i / 60) * 2 * Math.PI, major = i % 5 === 0;
    const r1 = major ? 100 : 103, r2 = 108;
    const l = document.createElementNS(ns, "line");
    l.setAttribute("x1", 110 + r1 * Math.cos(a)); l.setAttribute("y1", 110 + r1 * Math.sin(a));
    l.setAttribute("x2", 110 + r2 * Math.cos(a)); l.setAttribute("y2", 110 + r2 * Math.sin(a));
    if (major) l.setAttribute("class", "major");
    g.appendChild(l);
  }
})();

// ---------- state handling ----------
function currentElapsed() {
  if (!snap) return 0;
  return snap.state === "RUNNING" ? snap.elapsedMs + (performance.now() - receivedAt) : snap.elapsedMs;
}

function apply(s) {
  const prev = snap;
  snap = s;
  receivedAt = performance.now();

  const st = $("state");
  st.textContent = s.state;
  st.className = "state " + s.state.toLowerCase();

  const t = $("btnToggle");
  t.textContent = s.state === "RUNNING" ? "Pause" : s.state === "PAUSED" ? "Resume" : "Start";
  t.classList.toggle("pause", s.state === "RUNNING");
  $("btnLap").disabled = s.state !== "RUNNING";
  $("btnReset").disabled = s.state === "IDLE";
  $("session").textContent = s.session === "-" ? "No active session" : "Session " + s.session;

  renderLaps(s, prev);
  renderStats(s.server);

  // Refresh the file log after anything that writes to it. The writer thread is
  // asynchronous, so wait a moment for the row to reach the disk.
  const key = s.session + "|" + s.state + "|" + s.laps.length;
  if (key !== lastLogKey) { lastLogKey = key; setTimeout(loadLog, 250); }
}

function renderLaps(s, prev) {
  const sig = s.session + "|" + s.laps.length + "|" + s.best + "|" + s.worst;
  const body = $("lapBody");
  $("lapCount").textContent = s.laps.length + " recorded";
  $("lapEmpty").hidden = s.laps.length > 0 || s.state !== "IDLE";
  if (sig === renderedLaps) return;
  const isNew = prev && prev.session === s.session && s.laps.length > prev.laps.length;
  renderedLaps = sig;

  const best = s.laps.find((l) => l.n === s.best);
  const rows = [];
  if (s.state !== "IDLE") {
    rows.push(`<tr class="live"><td>${s.laps.length + 1}</td><td id="liveLap">-</td><td id="liveTotal">-</td><td></td></tr>`);
  }
  for (let i = s.laps.length - 1; i >= 0; i--) {
    const l = s.laps[i];
    const cls = [l.n === s.best ? "best" : "", l.n === s.worst ? "worst" : "", isNew && i === s.laps.length - 1 ? "new" : ""].join(" ");
    const tag = l.n === s.best ? '<span class="tag tag-best">best</span>' : l.n === s.worst ? '<span class="tag tag-worst">slowest</span>' : "";
    const delta = best && l.n !== best.n ? "+" + fmt(l.lapMs - best.lapMs) : "";
    rows.push(`<tr class="${cls}"><td>${l.n}</td><td>${fmt(l.lapMs)}${tag}</td><td>${fmt(l.totalMs)}</td><td class="delta">${delta}</td></tr>`);
  }
  body.innerHTML = rows.join("");
}

function renderStats(sv) {
  if (!sv) return;
  $("sThreads").textContent = sv.jvmThreads;
  $("sPool").textContent = sv.poolSize;
  $("sStreams").textContent = sv.streams;
  $("sReq").textContent = sv.requests;
  $("sWritten").textContent = sv.logWritten;
  $("sPending").textContent = sv.logPending;
  $("sFailed").textContent = sv.logFailed;
  $("logFile").textContent = sv.logFile;
  const err = $("logErr");
  err.hidden = !sv.logError;
  err.textContent = sv.logError ? "Last log error: " + sv.logError : "";
}

// ---------- animation loop ----------
function frame() {
  const ms = currentElapsed();
  const p = split(ms);
  $("main").textContent = p.main;
  $("frac").textContent = p.frac;
  $("ring").style.strokeDashoffset = RING * (1 - (ms % 60000) / 60000);

  const lastTotal = snap && snap.laps.length ? snap.laps[snap.laps.length - 1].totalMs : 0;
  $("lapNo").textContent = snap ? snap.laps.length + 1 : 1;
  $("lapTime").textContent = fmt(ms - lastTotal);
  const ll = $("liveLap"), lt = $("liveTotal");
  if (ll) { ll.textContent = fmt(ms - lastTotal); lt.textContent = fmt(ms); }
  requestAnimationFrame(frame);
}
requestAnimationFrame(frame);

// ---------- server communication ----------
async function action(name) {
  try {
    const res = await fetch("/api/" + name, { method: "POST" });
    const body = await res.json().catch(() => ({ error: "Bad response from server" }));
    if (!res.ok) throw new Error(body.error || res.statusText);
    apply(body);
  } catch (e) {
    toast(e.message === "Failed to fetch" ? "Server unreachable. Is the Java app still running?" : e.message);
  }
}

let toastTimer;
function toast(msg) {
  const t = $("toast");
  t.textContent = msg;
  t.hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (t.hidden = true), 2600);
}

function esc(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}

async function loadLog() {
  try {
    const res = await fetch("/api/log?limit=60");
    const body = await res.json();
    if (!res.ok) throw new Error(body.error || res.statusText);
    $("logFile").textContent = body.file;
    const rows = body.rows.slice().reverse().map((r) =>
      `<tr><td>${esc(r[0])}</td><td>${esc(r[1])}</td><td><span class="ev ev-${esc(r[2])}">${esc(r[2])}</span></td>` +
      `<td>${esc(r[3] || "")}</td><td>${esc(r[4] || "")}</td><td>${esc(r[5] || "")}</td></tr>`);
    $("logBody").innerHTML = rows.join("") ||
      '<tr><td colspan="6" class="muted" style="text-align:center">Log file is empty</td></tr>';
  } catch (e) {
    $("logBody").innerHTML = `<tr><td colspan="6" class="muted">Could not read log: ${esc(e.message)}</td></tr>`;
  }
}

function connect() {
  const conn = $("conn");
  const es = new EventSource("/api/stream");
  es.onopen = () => { conn.textContent = "Live"; conn.className = "pill pill-live"; };
  es.onmessage = (ev) => { try { apply(JSON.parse(ev.data)); } catch (_) { /* ignore a malformed frame */ } };
  es.onerror = () => { conn.textContent = "Reconnecting..."; conn.className = "pill pill-down"; };
}

// ---------- wiring ----------
$("btnToggle").addEventListener("click", () => action("toggle"));
$("btnLap").addEventListener("click", () => action("lap"));
$("btnReset").addEventListener("click", () => action("reset"));
$("btnRefresh").addEventListener("click", loadLog);

document.addEventListener("keydown", (e) => {
  if (e.repeat || e.ctrlKey || e.metaKey || e.altKey) return;
  if (e.target.closest && e.target.closest("button, a, input, textarea")) {
    if (e.code === "Space" || e.code === "Enter") return; // let focused buttons behave normally
  }
  if (e.code === "Space") { e.preventDefault(); action("toggle"); }
  else if (e.key === "l" || e.key === "L") action("lap");
  else if (e.key === "r" || e.key === "R") action("reset");
});

fetch("/api/state").then((r) => r.json()).then(apply).catch(() => {});
loadLog();
connect();
