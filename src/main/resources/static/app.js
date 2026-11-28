const $ = (s) => document.querySelector(s);
const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const n0 = (v) => (v == null ? "–" : Math.round(v));

async function api(path, body) {
  const res = await fetch("/api" + path, {
    method: body ? "POST" : "GET",
    headers: body ? { "Content-Type": "application/json" } : {},
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || res.statusText);
  return data;
}

const DECISION = {
  APPROVED: { ic: "✓", title: "Approved for publishing" },
  REJECTED: { ic: "✕", title: "Rejected: revise and resubmit" },
  DUPLICATE: { ic: "⧉", title: "Duplicate of another author's article" },
  OWN_DUPLICATE: { ic: "↺", title: "Same as one of your published articles" },
};
const STATUS_IC = { ok: "✓", cached: "⟳", stop: "■", fail: "✕", fallback: "!" };

let samples = [];

function pickSample(id) {
  const s = samples.find((x) => x.id === id);
  $("#title").value = s.title;
  $("#text").value = s.text.trim();
  $("#author").value = `${s.authorId}|${s.authorName}`;
  $("#sampleDesc").textContent = s.description;
  document.querySelectorAll("#samples .btn").forEach((b) => b.classList.toggle("active", b.dataset.id === id));
  score();
}

async function score() {
  const [authorId, authorName] = $("#author").value.split("|");
  $("#scoreBtn").disabled = true;
  try {
    const r = await api("/score", { title: $("#title").value, authorId, authorName, text: $("#text").value });
    render(r);
  } catch (e) {
    $("#results").innerHTML = `<div class="empty">${esc(e.message)}</div>`;
  } finally {
    $("#scoreBtn").disabled = false;
  }
}

function ring(score, threshold) {
  const r = 64, c = 2 * Math.PI * r, pct = Math.max(0, Math.min(100, score ?? 0)) / 100;
  const color = score >= threshold ? "var(--good)" : "var(--bad)";
  const tAngle = (threshold / 100) * 2 * Math.PI;
  const tx = 75 + Math.cos(tAngle) * r, ty = 75 + Math.sin(tAngle) * r;
  return `<div class="ring"><svg width="150" height="150" viewBox="0 0 150 150">
      <circle cx="75" cy="75" r="${r}" fill="none" stroke="var(--surface-2)" stroke-width="12"/>
      <circle cx="75" cy="75" r="${r}" fill="none" stroke="${color}" stroke-width="12" stroke-linecap="round"
        stroke-dasharray="${c}" stroke-dashoffset="${c * (1 - pct)}"/>
      <circle cx="${tx}" cy="${ty}" r="4" fill="var(--text)" opacity=".6"/></svg>
      <div class="val"><div><b>${n0(score)}</b><small>of 100 · pass ${threshold}</small></div></div></div>`;
}

function subRow(label, v) {
  return `<div class="sub-row"><span>${label}</span><div class="bar"><i style="width:${v ?? 0}%"></i></div><span>${n0(v)}</span></div>`;
}

function render(r) {
  const cfg = r.config;
  $("#cost").textContent = `est. cost $${r.estimatedCostUsd.toFixed(5)}${r.cacheHit ? " · cache hit" : ""}`;
  const d = DECISION[r.decision];
  const reason = r.rejectionReason || (r.decision === "APPROVED" ? `Scored ${n0(r.submissionScore)}; ${cfg.publishThreshold} needed.` : "");

  const flags = [];
  if (r.cacheHit) flags.push(`<span class="badge info">⟳ cache hit: no model calls</span>`);
  if (r.aiGeneratedFlagged) flags.push(`<span class="badge warn">AI-writing flagged (${n0(r.aiGeneratedScore)} > ${cfg.aiThreshold})</span>`);
  if (r.authenticityScore != null) flags.push(`<span class="badge bad">Authenticity penalty: originality ${n0(r.originalityScore)} → ${n0(r.authenticityScore)}</span>`);
  if (r.hiddenFromReaders) flags.push(`<span class="badge bad">Score hidden from readers</span>`);
  if (r.sendsImprovementReport && r.decision !== "DUPLICATE" && r.decision !== "OWN_DUPLICATE") flags.push(`<span class="badge">Below ${cfg.reportBelow}: author gets an improvement report</span>`);
  if (r.qualityFellBack) flags.push(`<span class="badge warn">Quality model unavailable: neutral 50</span>`);

  let html = `<div class="decision ${r.decision} fade-up"><div class="ic">${d.ic}</div><div><b>${d.title}</b><span>${esc(reason)}</span></div></div>
    ${flags.length ? `<div class="flags">${flags.join("")}</div>` : ""}`;

  if (r.decision === "DUPLICATE" || r.decision === "OWN_DUPLICATE") {
    const m = r.closestMatch;
    html += `<div class="sig"><h4>Matched article <b>${m.similarity != null ? "cosine " + m.similarity.toFixed(3) : ""}</b></h4>
      <div><b>${esc(m.title)}</b> <span class="faint">by ${esc(m.authorName)}</span></div>
      <div class="note">${r.decision === "DUPLICATE"
        ? `Above the ${cfg.duplicateThreshold} duplicate threshold, so the pipeline stopped before the quality, spam and AI-writing calls. No money was spent on a copy.`
        : "Same visible words as one of this author's live articles. Not plagiarism, but it can't be published twice."}</div></div>`;
    $("#results").innerHTML = html;
    renderTrace(r);
    return;
  }

  const q = r.qualityScore, o = r.originalityUsed, s = 100 - r.spamScore;
  const cq = 0.5 * q, co = 0.25 * o, cs = 0.25 * s;
  html += `<div class="head">${ring(r.submissionScore, cfg.publishThreshold)}
    <div class="formula">
      <div><code>0.50 × quality + 0.25 × ${r.authenticityScore != null ? "authenticity" : "originality"} + 0.25 × (100 − spam)</code></div>
      <div class="stack"><i class="q" style="width:${cq}%"></i><i class="o" style="width:${co}%"></i><i class="s" style="width:${cs}%"></i></div>
      <div class="legend"><span><i class="sw" style="background:var(--accent)"></i>quality ${cq.toFixed(1)}</span>
        <span><i class="sw" style="background:var(--accent-2)"></i>${r.authenticityScore != null ? "authenticity" : "originality"} ${co.toFixed(1)}</span>
        <span><i class="sw" style="background:#14b8a6"></i>anti-spam ${cs.toFixed(1)}</span></div>
    </div></div>`;

  const sub = r.qualitySubScores;
  const m = r.closestMatch;
  const simPct = Math.min(100, (r.maxSimilarity ?? 0) * 100);
  const runs = r.aiGeneratedRuns.map((v) => `<span class="pt" style="left:${v}%" title="run ${v}"></span>`).join("");

  html += `<div class="signals">
    <div class="sig"><h4>Quality rubric <b>${n0(q)}</b></h4>
      ${subRow("Readability", sub.readability)}${subRow("Structure", sub.structure)}${subRow("Clarity", sub.clarity)}${subRow("Grammar", sub.grammar)}
      ${r.feedback ? `<div class="note">“${esc(r.feedback)}”</div>` : ""}</div>
    <div class="sig"><h4>Originality <b>${n0(r.originalityScore)}</b></h4>
      <div class="scale"><div class="track" style="background:linear-gradient(90deg,var(--good) 0 70%,var(--warn) 70% 92%,var(--bad) 92%)"></div>
        <div class="mark" style="left:70%"><span>0.70</span></div><div class="mark" style="left:92%"><span>0.92</span></div>
        <span class="pt med" style="left:${simPct}%"></span></div>
      <div class="note">Closest: ${m ? `<b>${esc(m.title)}</b> by ${esc(m.authorName)}, cosine ${r.maxSimilarity.toFixed(3)}` : "nothing similar"}.
        100 at or below 0.70, falling to 0 at the 0.92 duplicate line.</div></div>
    <div class="sig"><h4>Spam <b>${n0(r.spamScore)}</b></h4>
      <div class="bar"><i style="width:${r.spamScore}%; background:linear-gradient(90deg,var(--warn),var(--bad))"></i></div>
      <div class="note">via ${esc(r.spamSource)}. Contributes ${cs.toFixed(1)} of 25 possible points.</div></div>
    <div class="sig"><h4>AI-writing (median of ${r.aiGeneratedRuns.length}) <b>${n0(r.aiGeneratedScore)}</b></h4>
      <div class="scale"><div class="track"></div><div class="mark" style="left:${cfg.aiThreshold}%"><span>flag &gt; ${cfg.aiThreshold}</span></div>
        ${runs}<span class="pt med" style="left:${r.aiGeneratedScore}%"></span></div>
      <div class="note">Runs: ${r.aiGeneratedRuns.map(n0).join(", ")}. The median means one odd run can't swing the result.
        ${r.aiGeneratedFlagged && r.authenticityScore == null ? "Flagged, but originality is high, so there's no penalty: polish isn't evidence." : ""}</div></div>
  </div>`;
  $("#results").innerHTML = html;
  renderTrace(r);
}

function renderTrace(r) {
  $("#trace").innerHTML = `<div class="trace">${r.trace.map((s, i) => `
    <div class="st fade-up" style="animation-delay:${i * 70}ms">
      <div class="ic ${s.status}">${STATUS_IC[s.status] || "·"}</div>
      <div><div class="lbl2">${esc(s.label)} <span class="badge ${s.status === "ok" ? "good" : s.status === "cached" ? "info" : s.status === "fail" ? "bad" : "warn"}">${s.status}</span></div>
        <div class="det">${esc(s.detail)}</div></div>
      <div class="t">${s.ms.toFixed(2)} ms${s.costUsd ? `<br>$${s.costUsd.toFixed(5)}` : ""}</div>
    </div>`).join("")}</div>`;
}

async function init() {
  const info = await api("/info");
  $("#mode").textContent = info.live ? "● Live: " + info.provider : "Offline heuristics (no API key)";
  $("#mode").className = "badge " + (info.live ? "good" : "");
  samples = await api("/samples");
  $("#samples").innerHTML = samples.map((s) => `<button class="btn sm" data-id="${s.id}">${esc(s.label)}</button>`).join("");
  document.querySelectorAll("#samples .btn").forEach((b) => (b.onclick = () => pickSample(b.dataset.id)));
  $("#scoreBtn").onclick = score;
  const corpus = await api("/corpus");
  $("#corpus").innerHTML = corpus.map((a) => `<div class="card"><div class="t">${esc(a.title)}</div>
    <div class="m">${esc(a.authorName)}</div><div class="p">${esc(a.text)}</div></div>`).join("");
  pickSample("ai-rewrite");
}

init();
