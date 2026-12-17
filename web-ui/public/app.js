// Agent Sandbox UI – plain ES module, no build step.

const AGENTS = {
  "claude-code": { label: "Claude Code", blurb: "Anthropic, CLI-Agent" },
  codex: { label: "Codex", blurb: "OpenAI, CLI-Agent" },
  opencode: { label: "OpenCode", blurb: "Open Source, mehrere Modelle" },
};
const STATUS = { running: "Läuft", stopped: "Gestoppt", starting: "Startet", stopping: "Stoppt", error: "Fehler" };

// ---------- auth: token comes once via #token=…, then lives in sessionStorage ----------
const tokenMatch = location.hash.match(/token=([\w-]+)/);
if (tokenMatch) {
  sessionStorage.setItem("token", tokenMatch[1]);
  history.replaceState(null, "", "/#/sandboxes");
}
const token = () => sessionStorage.getItem("token");

// ---------- helpers ----------
const esc = (v) => String(v ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
const $view = document.getElementById("view");

async function api(path, { method = "GET", body } = {}) {
  const res = await fetch(`/api/${path}`, {
    method,
    headers: { authorization: `Bearer ${token()}`, ...(body ? { "content-type": "application/json" } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const data = await res.json().catch(() => ({}));
  if (res.status === 401) {
    sessionStorage.removeItem("token");
    renderLogin();
    throw new Error("Nicht angemeldet");
  }
  if (!res.ok) throw new Error(data.error || `Fehler ${res.status}`);
  return data;
}

let toastTimer;
function toast(msg, isError = false) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.className = `show${isError ? " error" : ""}`;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (el.className = ""), 2800);
}

async function attempt(fn, okMsg) {
  try {
    await fn();
    if (okMsg) toast(okMsg);
  } catch (e) {
    toast(e.message, true);
  }
}

function since(iso) {
  if (!iso) return "–";
  const m = Math.round((Date.now() - new Date(iso).getTime()) / 60000);
  if (m < 1) return "gerade eben";
  if (m < 60) return `vor ${m} Min.`;
  const h = Math.round(m / 60);
  if (h < 24) return `vor ${h} Std.`;
  const d = Math.round(h / 24);
  return d === 1 ? "gestern" : `vor ${d} Tagen`;
}
const clock = (iso) => new Date(iso).toLocaleTimeString("de-DE", { hour: "2-digit", minute: "2-digit", second: "2-digit" });

// ---------- views ----------
let pollTimer;
/** Sandbox whose "So arbeitest du damit" panel is open. */
let openGuide = null;
const guideCache = new Map();

const LAUNCH_LABEL = { agent: "Im Terminal öffnen", shell: "Im Terminal öffnen", ide: "In IntelliJ öffnen" };

async function renderGuide(id) {
  const box = document.getElementById(`guide-${id}`);
  if (!box) return;
  try {
    const g = guideCache.get(id) ?? (await api(`sandboxes/${encodeURIComponent(id)}/guide`));
    guideCache.set(id, g);
    box.innerHTML = `
      <ol class="steps">
        ${g.steps.map((st) => `
          <li>
            <div class="step-text"><strong>${esc(st.title)}</strong><p>${esc(st.description)}</p></div>
            <div class="cmd">
              <code>${esc(st.command)}</code>
              <button type="button" data-copy="${esc(st.command)}">Kopieren</button>
              ${st.launchable ? `<button type="button" class="primary" data-open="${esc(st.id)}">${LAUNCH_LABEL[st.id]}</button>` : ""}
            </div>
          </li>`).join("")}
      </ol>
      <div class="guide-secrets">
        <strong>Secrets dieser Sandbox</strong>
        ${g.secrets?.length ? `<span>${g.secrets.map((x) => `<span class="mono">${esc(x.name)}</span> <span class="muted">(${x.scope === "global" ? "global" : "nur hier"})</span>`).join(", ")}</span>` : `<span class="muted">keine</span>`}
        <a class="button" href="#/secrets?scope=${encodeURIComponent(id)}">Secret nur für diese Sandbox anlegen</a>
      </div>
      <ul class="notes">${g.notes.map((n) => `<li>${esc(n)}</li>`).join("")}</ul>`;
    box.querySelectorAll("[data-copy]").forEach((b) => b.addEventListener("click", async () => {
      try {
        await navigator.clipboard.writeText(b.dataset.copy);
        toast("Befehl kopiert");
      } catch {
        // Fallback: select the command so ⌘C works.
        getSelection().selectAllChildren(b.previousElementSibling);
        toast("Befehl markiert, mit ⌘C kopieren");
      }
    }));
    box.querySelectorAll("[data-open]").forEach((b) => b.addEventListener("click", () =>
      attempt(async () => {
        const r = await api(`sandboxes/${encodeURIComponent(id)}/open`, { method: "POST", body: { step: b.dataset.open } });
        toast(r.demo ? `Demo: würde „${r.command}“ öffnen` : "Geöffnet");
      })));
  } catch (e) {
    box.innerHTML = `<div class="callout">${esc(e.message)}</div>`;
  }
}


const views = {
  async sandboxes() {
    const list = await api("sandboxes");
    const running = list.filter((s) => s.status === "running").length;
    $view.innerHTML = `
      <div class="page-head">
        <div>
          <h1>Sandboxen</h1>
          <p class="lede">Jede Sandbox ist ein isolierter Arbeitsplatz für einen Agenten, mit genau einem freigegebenen Projektordner.</p>
        </div>
        <a class="button primary" href="#/new">Neue Sandbox</a>
      </div>
      <div class="stats">
        <div class="panel stat"><b>${list.length}</b><span>Sandboxen</span></div>
        <div class="panel stat"><b>${running}</b><span>laufen gerade</span></div>
        <div class="panel stat"><b id="blocked-count">–</b><span>Zugriffe geblockt (letzte Stunde)</span></div>
      </div>
      <div class="panel">
        ${list.length ? `
        <table>
          <thead><tr><th>Name</th><th>Agent</th><th>Status</th><th>Gestartet</th><th></th></tr></thead>
          <tbody>
            ${list.map((s) => `
              <tr>
                <td><span class="name">${esc(s.name)}</span><span class="sub mono">${esc(s.projectPath)}</span></td>
                <td><span class="tag">${esc(AGENTS[s.agent]?.label ?? s.agent)}</span></td>
                <td><span class="pill ${esc(s.status)}">${STATUS[s.status] ?? esc(s.status)}</span></td>
                <td class="muted">${s.status === "running" ? since(s.startedAt) : "–"}</td>
                <td class="actions">
                  <button class="${openGuide === s.id ? "primary" : ""}" data-guide="${esc(s.id)}" aria-expanded="${openGuide === s.id}">So arbeitest du damit</button>
                  ${s.status === "stopped" || s.status === "error"
                    ? `<button data-act="start" data-id="${esc(s.id)}">Starten</button><button class="ghost" data-act="remove" data-id="${esc(s.id)}" data-name="${esc(s.name)}" title="Entfernen">Entfernen</button>`
                    : `<button data-act="stop" data-id="${esc(s.id)}" ${s.status !== "running" ? "disabled" : ""}>Stoppen</button>`}
                </td>
              </tr>
              ${openGuide === s.id ? `<tr class="guide-row"><td colspan="5"><div class="guide" id="guide-${esc(s.id)}"><div class="muted">Lade…</div></div></td></tr>` : ""}`).join("")}
          </tbody>
        </table>` : `<div class="empty">Noch keine Sandbox. <a href="#/new">Jetzt eine anlegen</a>.</div>`}
      </div>`;

    $view.querySelectorAll("button[data-act]").forEach((b) =>
      b.addEventListener("click", () => {
        const { act, id, name } = b.dataset;
        if (act === "remove" && !confirm(`Sandbox "${name}" entfernen? Der Projektordner bleibt erhalten.`)) return;
        attempt(async () => {
          if (act === "remove") await api(`sandboxes/${id}`, { method: "DELETE" });
          else await api(`sandboxes/${id}/${act}`, { method: "POST" });
          await views.sandboxes();
        });
      }),
    );

    $view.querySelectorAll("button[data-guide]").forEach((b) =>
      b.addEventListener("click", () => {
        openGuide = openGuide === b.dataset.guide ? null : b.dataset.guide;
        views.sandboxes();
      }),
    );
    if (openGuide && list.some((s) => s.id === openGuide)) renderGuide(openGuide);

    api("network-log?blocked=1&limit=1000").then((ev) => {
      const hourAgo = Date.now() - 3600_000;
      const el = document.getElementById("blocked-count");
      if (el) el.textContent = ev.filter((e) => new Date(e.time).getTime() > hourAgo).length;
    }).catch(() => {});

    // Keep transitional states (starting/stopping) fresh.
    if (list.some((s) => s.status === "starting" || s.status === "stopping")) {
      pollTimer = setTimeout(() => route() , 1000);
    }
  },

  async new() {
    const secrets = await api("secrets");
    $view.innerHTML = `
      <h1>Neue Sandbox</h1>
      <p class="lede">Der Agent sieht nur den gewählten Projektordner. Netzwerkzugriffe laufen über den Proxy und sind auf die erlaubten Domains beschränkt.</p>
      <div class="panel"><div class="panel-body">
        <form class="grid" id="create">
          <label>Agent
            <div class="agents">
              ${Object.entries(AGENTS).map(([id, a], i) => `
                <label class="agent-card"><input type="radio" name="agent" value="${id}" ${i === 0 ? "checked" : ""}><strong>${a.label}</strong><span>${a.blurb}</span></label>`).join("")}
            </div>
          </label>
          <div class="field">
            <span class="field-label">Projekt</span>
            <div class="segmented" role="radiogroup" aria-label="Projektquelle">
              <label><input type="radio" name="source" value="folder" checked><span>Lokaler Ordner</span></label>
              <label><input type="radio" name="source" value="repo"><span>GitHub / GitLab</span></label>
            </div>
            <div id="src-folder" class="field">
              <span class="hint">Wird in die Sandbox eingebunden. Alles andere auf deinem Mac bleibt unsichtbar.</span>
              <div class="inline"><input type="text" name="projectPath" placeholder="~/projects/…" aria-label="Projektordner"><button type="button" id="browse">Durchsuchen</button></div>
              <div id="picker"></div>
            </div>
            <div id="src-repo" class="field" hidden>
              <span class="hint">Das Repo wird auf deinem Mac geklont und dann wie ein Ordner eingebunden. Deine Git-Zugangsdaten bleiben außerhalb der Sandbox.</span>
              <div class="inline">
                <div class="segmented small" role="radiogroup" aria-label="Anbieter">
                  <label><input type="radio" name="host" value="github" checked><span>GitHub</span></label>
                  <label><input type="radio" name="host" value="gitlab"><span>GitLab</span></label>
                </div>
                <input type="search" id="repo-q" placeholder="Repos durchsuchen" aria-label="Repos durchsuchen">
              </div>
              <div id="repo-status" class="hint"></div>
              <div id="repo-list" class="picker"></div>
              <input type="text" name="repoUrl" placeholder="oder Adresse eingeben: https://… oder git@…" aria-label="Repo-Adresse">
              <span class="field-label">Klonen nach</span>
              <div class="inline"><input type="text" name="cloneDir" aria-label="Zielordner für den Klon"><button type="button" id="browse-clone">Durchsuchen</button></div>
              <div id="clone-picker"></div>
              <div class="target">Wird ausgecheckt nach <span class="mono" id="clone-target">…</span></div>
            </div>
          </div>
          <label>Name <span class="hint">Kleinbuchstaben, Ziffern und Bindestriche.</span>
            <input type="text" name="name" placeholder="z. B. order-service" required pattern="[a-z0-9][a-z0-9\\-]{1,40}">
          </label>
          <div class="field"><span class="field-label">Secrets</span>
            <span class="hint">Die Sandbox bekommt automatisch alle globalen Secrets${secrets.some((x) => x.scope === "global") ? ": " + secrets.filter((x) => x.scope === "global").map((x) => `<span class="mono">${esc(x.name)}</span>`).join(", ") : ""}. Secrets nur für diese Sandbox legst du danach unter „So arbeitest du damit“ an.</span>
          </div>
          <span class="check"><input type="checkbox" name="startNow" checked> Direkt starten</span>
          <div><button class="primary" type="submit" id="submit">Sandbox anlegen</button></div>
        </form>
      </div></div>`;

    const form = document.getElementById("create");
    const pathInput = form.projectPath;
    const suggestName = (v) => {
      if (!form.name.dataset.touched) form.name.value = (v.replace(/\.git$/, "").split(/[/:]/).filter(Boolean).pop() ?? "").toLowerCase().replace(/[^a-z0-9-]+/g, "-");
    };
    pathInput.addEventListener("input", () => suggestName(pathInput.value));
    form.repoUrl.addEventListener("input", () => {
      suggestName(form.repoUrl.value);
      document.querySelectorAll("#repo-list .row").forEach((r) => r.classList.toggle("selected", r.dataset.url === form.repoUrl.value));
    });

    // --- source switch: local folder vs. repository ---
    const source = () => form.source.value;
    form.querySelectorAll("[name=source]").forEach((r) => r.addEventListener("change", () => {
      document.getElementById("src-folder").hidden = source() !== "folder";
      document.getElementById("src-repo").hidden = source() !== "repo";
      document.getElementById("submit").textContent = source() === "repo" ? "Klonen und Sandbox anlegen" : "Sandbox anlegen";
      if (source() === "repo") loadRepos();
    }));

    let providers;
    let searchTimer;
    async function loadRepos() {
      const host = form.host.value;
      const statusEl = document.getElementById("repo-status");
      const listEl = document.getElementById("repo-list");
      try {
        providers ??= await api("repo-providers");
        const p = providers.find((x) => x.host === host);
        statusEl.textContent = p?.note ?? "";
        if (!p?.connected) { listEl.innerHTML = `<div class="empty">Keine Liste verfügbar. Adresse unten eingeben.</div>`; return; }
        listEl.innerHTML = `<div class="empty">Lade Repos…</div>`;
        const q = document.getElementById("repo-q").value;
        const repos = await api(`repos?host=${host}&q=${encodeURIComponent(q)}`);
        listEl.innerHTML = repos.map((r) => `
          <button type="button" class="row repo ${r.cloneUrl === form.repoUrl.value ? "selected" : ""}" data-url="${esc(r.cloneUrl)}">
            <span><span class="name">${esc(r.fullName)}</span>${r.private ? ` <span class="pill">Privat</span>` : ""}<span class="sub">${esc(r.description ?? "")}</span></span>
            <span class="muted">${since(r.updatedAt)}</span>
          </button>`).join("") || `<div class="empty">Keine Treffer</div>`;
        listEl.querySelectorAll("[data-url]").forEach((b) => b.addEventListener("click", () => {
          form.repoUrl.value = b.dataset.url;
          form.repoUrl.dispatchEvent(new Event("input"));
        }));
      } catch (e) {
        listEl.innerHTML = `<div class="empty">${esc(e.message)}</div>`;
      }
    }
    form.querySelectorAll("[name=host]").forEach((r) => r.addEventListener("change", loadRepos));
    document.getElementById("repo-q").addEventListener("input", () => { clearTimeout(searchTimer); searchTimer = setTimeout(loadRepos, 250); });
    form.name.addEventListener("input", () => (form.name.dataset.touched = "1"));

    // --- clone target preview ---
    const updateTarget = () => {
      const dir = (form.cloneDir.value || "~/agent-sandbox/workspaces").replace(/\/+$/, "");
      document.getElementById("clone-target").textContent = `${dir}/${form.name.value || "<name>"}`;
    };
    api("repo-workspace").then((w) => { if (!form.cloneDir.value) form.cloneDir.value = w.dir; updateTarget(); }).catch(() => {});
    form.name.addEventListener("input", updateTarget);
    form.cloneDir.addEventListener("input", updateTarget);
    form.repoUrl.addEventListener("input", updateTarget);
    document.getElementById("browse-clone").addEventListener("click", () => openPicker(form.cloneDir.value || null, form.cloneDir, "clone-picker"));

    document.getElementById("browse").addEventListener("click", () => openPicker(pathInput.value || null));
    async function openPicker(path, target = pathInput, boxId = "picker") {
      const box = document.getElementById(boxId);
      await attempt(async () => {
        // A folder that does not exist yet (e.g. the workspace dir) falls back to the home directory.
        const d = await api(`folders${path ? `?path=${encodeURIComponent(path)}` : ""}`).catch((e) => (path ? api("folders") : Promise.reject(e)));
        box.innerHTML = `<div class="picker">
          <div class="picker-head"><span>${esc(d.path)}</span><span>${d.parent ? `<button type="button" data-go="${esc(d.parent)}">↑ Hoch</button>` : ""}<button type="button" class="primary" data-pick="${esc(d.path)}">Diesen Ordner wählen</button></span></div>
          ${d.folders.map((f) => `<button type="button" class="row" data-go="${esc(d.path + "/" + f)}">${esc(f)}</button>`).join("") || `<div class="empty">Keine Unterordner</div>`}
        </div>`;
        box.querySelectorAll("[data-go]").forEach((b) => b.addEventListener("click", () => openPicker(b.dataset.go, target, boxId)));
        box.querySelector("[data-pick]").addEventListener("click", (e) => {
          target.value = e.currentTarget.dataset.pick;
          target.dispatchEvent(new Event("input"));
          box.innerHTML = "";
        });
      });
    }

    form.addEventListener("submit", (e) => {
      e.preventDefault();
      const fd = new FormData(form);
      const btn = document.getElementById("submit");
      attempt(async () => {
        let projectPath = fd.get("projectPath");
        if (source() === "repo") {
          if (!fd.get("repoUrl")) throw new Error("Bitte ein Repo auswählen oder eine Adresse eingeben");
          btn.disabled = true;
          btn.textContent = "Klone…";
          try {
            const clone = await api("repos/clone", { method: "POST", body: { url: fd.get("repoUrl"), name: fd.get("name"), dir: fd.get("cloneDir") } });
            projectPath = clone.path;
            if (clone.reused) toast(`${clone.path} gab es schon, wird wiederverwendet`);
          } finally {
            btn.disabled = false;
            btn.textContent = "Klonen und Sandbox anlegen";
          }
        } else if (!projectPath) {
          throw new Error("Bitte einen Projektordner wählen");
        }
        const created = await api("sandboxes", {
          method: "POST",
          body: { agent: fd.get("agent"), projectPath, name: fd.get("name"), secrets: fd.getAll("secrets"), startNow: fd.get("startNow") === "on" },
        });
        openGuide = created.id;
        location.hash = "#/sandboxes";
      }, "Sandbox angelegt");
    });
  },

  async secrets() {
    const [list, sandboxes] = await Promise.all([api("secrets"), api("sandboxes")]);
    const preset = new URLSearchParams(location.hash.split("?")[1] ?? "").get("scope") ?? "global";
    const nameOf = (sc) => sandboxes.find((x) => x.id === sc)?.name ?? sc;
    const scopeLabel = (sc) => (sc === "global" ? `<span class="pill">Alle Sandboxen</span>` : `<span class="tag">nur ${esc(nameOf(sc))}</span>`);
    $view.innerHTML = `
      <h1>Secrets</h1>
      <p class="lede">API-Keys und Tokens verlassen nie deinen Mac. Die Sandbox sieht nur einen Platzhalter, der Proxy ersetzt ihn beim Aufruf der eingetragenen Hosts.</p>
      <div class="callout info">
        <strong>Global oder pro Sandbox?</strong> Globale Secrets bekommt jede Sandbox, auch neue. Ein Secret nur für eine Sandbox
        bekommt ausschließlich diese Sandbox. Das passt z. B. für ein Projekt-Token, das andere Agents nicht sehen sollen.
        Eine Sandbox muss dafür schon existieren.
      </div>
      <div class="panel">
        ${list.length ? `<table>
          <thead><tr><th>Name</th><th>Gilt für</th><th>Wert</th><th>Nur an Hosts</th><th></th></tr></thead>
          <tbody>${list.map((s) => `
            <tr>
              <td class="mono name">${esc(s.name)}</td>
              <td>${scopeLabel(s.scope)}</td>
              <td class="mono muted">${esc(s.hint)}</td>
              <td class="mono">${esc(s.hosts.join(", ") || "–")}</td>
              <td class="actions"><button class="ghost" data-del="${esc(s.name)}" data-scope="${esc(s.scope)}">Löschen</button></td>
            </tr>`).join("")}</tbody>
        </table>` : `<div class="empty">Noch keine Secrets.</div>`}
      </div>
      <div class="panel"><div class="panel-body">
        <h2>Secret hinzufügen oder ersetzen</h2>
        <form class="grid" id="add">
          <label>Gilt für
            <select name="scope">
              <option value="global">Alle Sandboxen (global)</option>
              ${sandboxes.map((sb) => `<option value="${esc(sb.id)}" ${sb.id === preset ? "selected" : ""}>Nur Sandbox ${esc(sb.name)}</option>`).join("")}
            </select>
          </label>
          <label>Name <span class="hint">Umgebungsvariable wie NEXUS_TOKEN, oder ein bekannter Dienst wie anthropic, openai, github (dann ohne Hosts).</span>
            <input type="text" name="name" placeholder="NEXUS_TOKEN" required autocomplete="off"></label>
          <label>Wert <input type="password" name="value" required autocomplete="new-password"></label>
          <label>Hosts <span class="hint">Komma-getrennt. Nur an diese Hosts setzt der Proxy den Wert ein.</span><input type="text" name="hosts" placeholder="nexus.intern.example"></label>
          <div><button class="primary" type="submit">Speichern</button></div>
        </form>
      </div></div>`;

    $view.querySelectorAll("[data-del]").forEach((b) => b.addEventListener("click", () => {
      const { del, scope } = b.dataset;
      if (!confirm(`Secret ${del} (${scope === "global" ? "alle Sandboxen" : "nur " + nameOf(scope)}) löschen?`)) return;
      attempt(async () => {
        await api(`secrets/${encodeURIComponent(del)}?scope=${encodeURIComponent(scope)}`, { method: "DELETE" });
        guideCache.clear();
        await views.secrets();
      }, "Secret gelöscht");
    }));
    document.getElementById("add").addEventListener("submit", (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      attempt(async () => {
        await api(`secrets/${encodeURIComponent(fd.get("name"))}`, { method: "PUT", body: { value: fd.get("value"), hosts: fd.get("hosts"), scope: fd.get("scope") } });
        guideCache.clear();
        await views.secrets();
      }, "Secret gespeichert");
    });
  },

  async domains() {
    const list = await api("domains");
    $view.innerHTML = `
      <h1>Erlaubte Domains</h1>
      <p class="lede">Alles, was hier nicht steht, blockt der Proxy. Die Standard-Domains braucht der jeweilige Agent zum Arbeiten.</p>
      <div class="panel">
        <form class="toolbar" id="add">
          <input type="text" name="domain" placeholder="example.com oder *.example.com" required class="grow2">
          <input type="text" name="note" placeholder="Notiz (optional)" class="grow1">
          <button class="primary" type="submit">Hinzufügen</button>
        </form>
        <table>
          <thead><tr><th>Domain</th><th>Notiz</th><th>Herkunft</th><th></th></tr></thead>
          <tbody>${list.map((d) => `
            <tr>
              <td class="mono name">${esc(d.domain)}</td>
              <td class="muted">${esc(d.note ?? "")}</td>
              <td>${d.builtin ? `<span class="pill">Standard</span>` : `<span class="tag">Eigene</span>`}</td>
              <td class="actions">${d.builtin ? "" : `<button class="ghost" data-del="${esc(d.domain)}">Entfernen</button>`}</td>
            </tr>`).join("")}</tbody>
        </table>
      </div>`;

    $view.querySelectorAll("[data-del]").forEach((b) => b.addEventListener("click", () =>
      attempt(async () => { await api(`domains/${encodeURIComponent(b.dataset.del)}`, { method: "DELETE" }); await views.domains(); }, "Domain entfernt")));
    document.getElementById("add").addEventListener("submit", (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      attempt(async () => { await api("domains", { method: "POST", body: { domain: fd.get("domain"), note: fd.get("note") } }); await views.domains(); }, "Domain freigegeben");
    });
  },

  async network() {
    const onlyBlocked = sessionStorage.getItem("onlyBlocked") === "1";
    const events = await api(`network-log?limit=200${onlyBlocked ? "&blocked=1" : ""}`);
    $view.innerHTML = `
      <h1>Netzwerk-Log</h1>
      <p class="lede">Was die Agents nach draußen versucht haben. Ein geblockter Zugriff lässt sich mit einem Klick freigeben.</p>
      <div class="panel">
        <div class="toolbar">
          <label class="check"><input type="checkbox" id="only-blocked" ${onlyBlocked ? "checked" : ""}> Nur geblockte</label>
          <span class="muted push">${events.length} Einträge</span>
          <button id="refresh">Aktualisieren</button>
        </div>
        ${events.length ? `<table>
          <thead><tr><th>Zeit</th><th>Sandbox</th><th>Ziel</th><th>Ergebnis</th><th></th></tr></thead>
          <tbody>${events.map((e) => `
            <tr>
              <td class="mono muted">${clock(e.time)}</td>
              <td>${esc(e.sandboxName)}</td>
              <td><span class="mono"><span class="muted">${esc(e.method)}</span> ${esc(e.host)}</span><span class="sub mono">${esc(e.path)}</span></td>
              <td><span class="pill ${esc(e.action)}">${e.action === "blocked" ? "Geblockt" : "Erlaubt"}</span>${e.reason ? `<span class="sub">${esc(e.reason)}</span>` : ""}</td>
              <td class="actions">${e.action === "blocked" && !/^\d/.test(e.host) ? `<button data-allow="${esc(e.host)}">Freigeben</button>` : ""}</td>
            </tr>`).join("")}</tbody>
        </table>` : `<div class="empty">Keine Einträge.</div>`}
      </div>`;

    document.getElementById("only-blocked").addEventListener("change", (e) => {
      sessionStorage.setItem("onlyBlocked", e.target.checked ? "1" : "0");
      views.network();
    });
    document.getElementById("refresh").addEventListener("click", () => views.network());
    $view.querySelectorAll("[data-allow]").forEach((b) => b.addEventListener("click", () => {
      if (!confirm(`${b.dataset.allow} für alle Sandboxen freigeben?`)) return;
      attempt(() => api("domains", { method: "POST", body: { domain: b.dataset.allow, note: "aus Netzwerk-Log freigegeben" } }), `${b.dataset.allow} freigegeben`);
    }));
  },

  async mcp() {
    const m = await api("mcp");
    const managed = m.managedBy;
    $view.innerHTML = `
      <h1>IntelliJ-MCP</h1>
      <p class="lede">Gibt Agents in der Sandbox Zugriff auf deine IDE: Suche, Inspections, Refactorings. Werkzeuge, die Code direkt auf deinem Mac ausführen, sind gesperrt, sonst wäre die Sandbox umgehbar.</p>
      ${m.unfilteredRegistered ? `
        <div class="callout">
          <strong>Ungefilterter IDE-Zugang „idea“ ist noch registriert.</strong> Darüber kämen Agents an Terminal und Run-Konfigurationen.
          Neue Sandboxen bekommen ihn nicht, trotzdem besser entfernen. sbx kann ihn außerdem nicht zusammen mit „idea-safe“ laden.
          <div class="callout-actions"><button id="rm-unfiltered" class="danger">„idea“ entfernen</button></div>
        </div>` : ""}
      ${managed ? `
        <div class="callout info"><strong>Verwaltet vom ${esc(managed.name)}.</strong> ${esc(managed.note)}
          ${m.enabled ? `<span class="sub">Neue Sandboxen bekommen den gefilterten Zugang „idea-safe“ automatisch. Für eine schon laufende Sandbox: <span class="mono">sbx mcp load idea-safe --sandbox &lt;name&gt;</span></span>` : ""}
        </div>` : ""}
      <div class="panel"><div class="group">
        <div class="group-main">
          <strong>${managed ? `Gefilterter IDE-Zugang ${m.enabled ? "eingerichtet" : "nicht eingerichtet"}` : "IDE-Integration aktiv"}</strong>
          <p>${managed ? "Das Plugin prüft jeden Aufruf und beschränkt ihn auf den Projektordner der aufrufenden Sandbox." : "Der Proxy reicht MCP-Aufrufe an IntelliJ weiter und filtert dabei die gesperrten Werkzeuge."}</p>
          ${managed
            ? `<span class="mono muted">${esc(m.ideEndpoint)}</span>`
            : `<div class="inline narrow"><input type="url" id="endpoint" value="${esc(m.ideEndpoint)}"><button id="save-endpoint">Speichern</button></div>`}
        </div>
        ${managed ? `<span class="pill ${m.enabled ? "running" : ""}">${m.enabled ? "Aktiv" : "Aus"}</span>` : `<label class="toggle"><input type="checkbox" id="enabled" ${m.enabled ? "checked" : ""}><span></span></label>`}
      </div></div>
      <div class="panel ${m.enabled || managed ? "" : "is-disabled"}">
        ${m.groups.map((g) => `
          <div class="group">
            <div class="group-main">
              <strong>${esc(g.label)}</strong>${g.risky ? `<span class="risk">Umgeht die Sandbox</span>` : ""}
              <p>${esc(g.description)}</p>
              <div class="tools">${g.tools.map((t) => `<code>${esc(t)}</code>`).join("")}</div>
            </div>
            ${managed
              ? `<span class="pill ${g.allowed ? "allowed" : "blocked"}">${g.allowed ? "Erlaubt" : "Gesperrt"}</span>`
              : `<label class="toggle" title="${g.allowed ? "Erlaubt" : "Gesperrt"}"><input type="checkbox" data-group="${esc(g.id)}" data-risky="${g.risky}" ${g.allowed ? "checked" : ""}><span></span></label>`}
          </div>`).join("")}
      </div>`;

    document.getElementById("rm-unfiltered")?.addEventListener("click", () => {
      if (!confirm("Den ungefilterten IDE-Zugang „idea“ aus sbx entfernen? Sandboxen, die ihn schon geladen haben, verlieren ihn.")) return;
      attempt(async () => { await api("mcp", { method: "PUT", body: { removeUnfiltered: true } }); await views.mcp(); }, "„idea“ entfernt");
    });
    document.getElementById("enabled")?.addEventListener("change", (e) =>
      attempt(async () => { await api("mcp", { method: "PUT", body: { enabled: e.target.checked } }); await views.mcp(); }));
    document.getElementById("save-endpoint")?.addEventListener("click", () =>
      attempt(() => api("mcp", { method: "PUT", body: { ideEndpoint: document.getElementById("endpoint").value } }), "Adresse gespeichert"));
    $view.querySelectorAll("[data-group]").forEach((cb) => cb.addEventListener("change", () => {
      if (cb.checked && cb.dataset.risky === "true" && !confirm("Dieses Werkzeug führt Code außerhalb der Sandbox aus. Der Agent könnte damit an deine Secrets und Dateien kommen. Trotzdem erlauben?")) {
        cb.checked = false;
        return;
      }
      attempt(() => api("mcp", { method: "PUT", body: { groups: [{ id: cb.dataset.group, allowed: cb.checked }] } }), cb.checked ? "Erlaubt" : "Gesperrt");
    }));
  },
};

// ---------- router ----------
function renderLogin() {
  $view.innerHTML = `
    <div class="login panel"><div class="panel-body">
      <h1>Anmeldung nötig</h1>
      <p class="lede">Öffne die Adresse, die beim Start im Terminal angezeigt wurde. Sie enthält dein Zugriffs-Token.</p>
      <form class="inline" id="login"><input type="password" name="token" placeholder="Token einfügen" required><button class="primary">Anmelden</button></form>
    </div></div>`;
  document.getElementById("login").addEventListener("submit", (e) => {
    e.preventDefault();
    sessionStorage.setItem("token", new FormData(e.target).get("token").trim());
    boot();
  });
}

async function route() {
  clearTimeout(pollTimer);
  const name = location.hash.replace(/^#\//, "").split("?")[0] || "sandboxes";
  const view = views[name] ?? views.sandboxes;
  document.querySelectorAll("nav a").forEach((a) => a.classList.toggle("active", a.dataset.route === name));
  try {
    await view();
  } catch (e) {
    if (e.message !== "Nicht angemeldet") $view.innerHTML = `<div class="callout">${esc(e.message)}</div>`;
  }
}

async function boot() {
  if (!token()) return renderLogin();
  try {
    const info = await api("info");
    document.getElementById("backend-info").innerHTML = `<strong>Backend: ${esc(info.label)}</strong>${esc(info.note ?? "")}`;
    route();
  } catch {}
}

window.addEventListener("hashchange", route);
boot();
