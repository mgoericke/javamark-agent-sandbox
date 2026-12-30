// Agent Sandbox UI – plain ES module, no build step.

const AGENTS = {
  "claude-code": { label: "Claude Code", blurb: "Anthropic, CLI agent" },
  codex: { label: "Codex", blurb: "OpenAI, CLI agent" },
  opencode: { label: "OpenCode", blurb: "Open source, many models" },
};
const STATUS = { running: "Running", stopped: "Stopped", starting: "Starting", stopping: "Stopping", error: "Error" };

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
    throw new Error("Not signed in");
  }
  if (!res.ok) throw new Error(data.error || `Error ${res.status}`);
  return data;
}

let toastTimer;
function toast(msg, isError = false) {
  const el = document.getElementById("toast");
  el.textContent = msg;
  el.className = `show${isError ? " error" : ""}`;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => (el.className = ""), isError ? 9000 : 2800);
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
  if (m < 1) return "just now";
  if (m < 60) return `${m} min ago`;
  const h = Math.round(m / 60);
  if (h < 24) return `${h} h ago`;
  const d = Math.round(h / 24);
  return d === 1 ? "yesterday" : `${d} days ago`;
}
const clock = (iso) => new Date(iso).toLocaleTimeString(undefined, { hour: "2-digit", minute: "2-digit", second: "2-digit" });

const lines = (v) => String(v ?? "").split("\n").map((l) => l.trim()).filter(Boolean);

/** Looks up each kit in sbx and shows what it is, opens and runs. `wanted` is the kind that belongs in the field. */
async function checkKits(entries, box) {
  box.innerHTML = entries.length ? `<div class="hint">Checking…</div>` : `<div class="hint">No kits entered.</div>`;
  const results = await Promise.all(entries.map(async ({ kit, wanted }) => {
    try {
      const k = await api("kits/inspect", { method: "POST", body: { kit } });
      const wrong = wanted && k.kind !== wanted
        ? (wanted === "mixin" ? "This is an agent kit. It belongs in the agent kit field." : "This is an add-on (mixin). It belongs in the add-on kits field.") : "";
      return `<div class="kit">
        <strong>${esc(k.name)}</strong> <span class="pill ${wrong ? "blocked" : "allowed"}">${k.kind === "mixin" ? "Add-on" : "Agent"}</span>
        ${wrong ? `<p class="bad">${wrong}</p>` : ""}
        <p>${esc(k.description)}</p>
        ${k.domains.length ? `<p>Opens network access to: <span class="mono">${esc(k.domains.join(", "))}</span></p>` : ""}
        ${k.installs.length ? `<p>Runs in the sandbox on creation: ${esc(k.installs.join("; "))}</p>` : ""}
        ${k.args.length ? `<p>Arguments: ${k.args.map((a) => `<span class="mono" title="${esc(a.description ?? "")}">${esc(a.name)}${a.required ? " (required)" : a.default ? `=${esc(a.default)}` : ""}</span>`).join(", ")}</p>` : ""}
      </div>`;
    } catch (e) {
      return `<div class="kit"><strong class="mono">${esc(kit)}</strong> <span class="pill blocked">Not usable</span><p class="bad">${esc(e.message)}</p></div>`;
    }
  }));
  if (entries.length) box.innerHTML = results.join("");
}

/** Folder picker below an input; folders that do not exist yet fall back to the home directory. */
async function openPicker(path, target, box) {
  await attempt(async () => {
    const d = await api(`folders${path ? `?path=${encodeURIComponent(path)}` : ""}`).catch((e) => (path ? api("folders") : Promise.reject(e)));
    box.innerHTML = `<div class="picker">
      <div class="picker-head"><span>${esc(d.path)}</span><span>${d.parent ? `<button type="button" data-go="${esc(d.parent)}">↑ Up</button>` : ""}<button type="button" class="primary" data-pick="${esc(d.path)}">Choose this folder</button></span></div>
      ${d.folders.map((f) => `<button type="button" class="row" data-go="${esc(d.path + "/" + f)}">${esc(f)}</button>`).join("") || `<div class="empty">No subfolders</div>`}
    </div>`;
    box.querySelectorAll("[data-go]").forEach((b) => b.addEventListener("click", () => openPicker(b.dataset.go, target, box)));
    box.querySelector("[data-pick]").addEventListener("click", (e) => {
      target.value = e.currentTarget.dataset.pick;
      target.dispatchEvent(new Event("input"));
      box.innerHTML = "";
    });
  });
}

/** Runs the file in a terminal. Where that cannot be opened from here, the command is shown for copying. */
async function openEnv(dir, recreate, box) {
  const r = await api("env-file/open", { method: "POST", body: { dir, recreate } });
  toast(r.demo ? "Demo: nothing was opened" : r.opened ? "Opened in Terminal. sbx asks there before it changes anything." : "Run this command in a terminal");
  box.querySelector(".cmd")?.remove();
  box.insertAdjacentHTML("beforeend", `<div class="cmd"><code>${esc(r.command)}</code><button type="button">Copy</button></div>`);
  box.querySelector(".cmd button").addEventListener("click", () => attempt(() => navigator.clipboard.writeText(r.command), "Command copied"));
}

/** What the project's sbxenv.yaml sets up, how it differs from an existing sandbox, and the buttons to start it. */
function showEnvStart(box, dir, env, reload) {
  const edit = `<a class="button" href="#/env?dir=${encodeURIComponent(dir)}">Edit file</a>`;
  if (!env.ok) {
    box.innerHTML = `<div class="callout"><strong>sbx cannot use this file.</strong> <span class="mono">${esc(env.error)}</span><div class="callout-actions">${edit}</div></div>`;
    return;
  }
  const row = (label, items) => items.length
    ? `<tr><th scope="row">${label}</th><td>${items.map((i) => `<div class="mono">${esc(i)}</div>`).join("")}</td></tr>` : "";
  const sb = env.sandbox;
  const changed = sb?.differences.length > 0;
  box.innerHTML = `
    <table class="facts">
      ${row("Name", [env.name])}${row("Agent", [env.agent])}${row("Kits", env.kits)}${row("Folders", env.folders)}${row("Ports", env.ports)}${row("Resources", env.options)}
    </table>
    ${env.hostCommands.length ? `<div class="callout"><strong>This file runs commands on your computer,</strong> outside the sandbox:
      ${env.hostCommands.map((c) => `<div class="mono">${esc(c)}</div>`).join("")}
      Only continue if you trust them. sbx asks again in the terminal, each time you start.</div>` : ""}
    ${env.conflict ? `<div class="callout"><strong>The name "${esc(env.name)}" is taken.</strong> That sandbox belongs to <span class="mono">${esc(env.conflict)}</span>. Change <span class="mono">name</span> in the file.</div>` : ""}
    ${sb ? `<div class="callout ${changed || sb.fileWritable ? "" : "info"}">
      <strong>This sandbox already exists${changed ? ", but does not match the file." : "."}</strong>
      ${changed ? `<div>Not active in it:</div><ul>${sb.differences.map((d) => `<li class="mono">${esc(d)}</li>`).join("")}</ul>
        <div>These changes only take effect when the sandbox is created again.</div>` : ""}
      ${sb.fileWritable ? `<div>It was created without the file, so the agent in it can change the file. Recreate the sandbox to protect it.</div>` : ""}
    </div>` : ""}
    <details><summary>Full plan from sbx</summary><pre class="plan">${esc(env.plan)}</pre></details>
    <div class="inline">
      ${env.conflict ? "" : sb ? `
        <button type="button" class="primary" data-run>${changed ? "Connect without these changes" : "Connect in Terminal"}</button>
        ${changed || sb.fileWritable ? `<button type="button" class="danger" data-recreate>Recreate sandbox…</button>` : ""}`
        : `<button type="button" class="primary" data-run>Create sandbox in Terminal</button>`}
      ${edit}<button type="button" data-reload>Check again</button>
    </div>`;
  box.querySelector("[data-run]")?.addEventListener("click", () => attempt(() => openEnv(dir, false, box)));
  box.querySelector("[data-recreate]")?.addEventListener("click", () => {
    if (!confirm(`Delete sandbox "${env.name}" and create it again from the file?\n\nKept: the project folder and other folders on your computer.\nLost: everything that exists only in the sandbox, such as installed programs, plus its own secrets and network rules. Claude's session history is only kept with the claude-sessions kit.\n\nsbx asks again in the terminal before it deletes anything.`)) return;
    attempt(() => openEnv(dir, true, box));
  });
  box.querySelector("[data-reload]")?.addEventListener("click", reload);
}

// ---------- views ----------
let pollTimer;
/** Sandbox whose "How to work with it" panel is open. */
let openGuide = null;
const guideCache = new Map();

const LAUNCH_LABEL = { agent: "Open in Terminal", shell: "Open in Terminal", ide: "Open in IntelliJ" };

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
              <button type="button" data-copy="${esc(st.command)}">Copy</button>
              ${st.launchable ? `<button type="button" class="primary" data-open="${esc(st.id)}">${LAUNCH_LABEL[st.id]}</button>` : ""}
            </div>
          </li>`).join("")}
      </ol>
      <div class="guide-secrets">
        <strong>Secrets of this sandbox</strong>
        ${g.secrets?.length ? `<span>${g.secrets.map((x) => `<span class="mono">${esc(x.name)}</span> <span class="muted">(${x.scope === "global" ? "global" : "this sandbox only"})</span>`).join(", ")}</span>` : `<span class="muted">none</span>`}
        <a class="button" href="#/secrets?scope=${encodeURIComponent(id)}">Add a secret for this sandbox only</a>
      </div>
      <ul class="notes">${g.notes.map((n) => `<li>${esc(n)}</li>`).join("")}</ul>`;
    box.querySelectorAll("[data-copy]").forEach((b) => b.addEventListener("click", async () => {
      try {
        await navigator.clipboard.writeText(b.dataset.copy);
        toast("Command copied");
      } catch {
        // Fallback: select the command so ⌘C works.
        getSelection().selectAllChildren(b.previousElementSibling);
        toast("Command selected, press ⌘C to copy");
      }
    }));
    box.querySelectorAll("[data-open]").forEach((b) => b.addEventListener("click", () =>
      attempt(async () => {
        const r = await api(`sandboxes/${encodeURIComponent(id)}/open`, { method: "POST", body: { step: b.dataset.open } });
        toast(r.demo ? `Demo: would open "${r.command}"` : "Opened");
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
          <h1>Sandboxes</h1>
          <p class="lede">Each sandbox is an isolated workspace for one agent, with exactly one shared project folder.</p>
        </div>
        <a class="button primary" href="#/new">New sandbox</a>
      </div>
      <div class="stats">
        <div class="panel stat"><b>${list.length}</b><span>sandboxes</span></div>
        <div class="panel stat"><b>${running}</b><span>running now</span></div>
        <div class="panel stat"><b id="blocked-count">–</b><span>requests blocked (last hour)</span></div>
      </div>
      <div class="panel">
        ${list.length ? `
        <table>
          <thead><tr><th>Name</th><th>Agent</th><th>Status</th><th>Started</th><th></th></tr></thead>
          <tbody>
            ${list.map((s) => `
              <tr>
                <td><span class="name">${esc(s.name)}</span><span class="sub mono">${esc(s.projectPath)}</span></td>
                <td><span class="tag">${esc(AGENTS[s.agent]?.label ?? s.agent)}</span></td>
                <td><span class="pill ${esc(s.status)}">${STATUS[s.status] ?? esc(s.status)}</span></td>
                <td class="muted">${s.status === "running" ? since(s.startedAt) : "–"}</td>
                <td class="actions">
                  <button class="${openGuide === s.id ? "primary" : ""}" data-guide="${esc(s.id)}" aria-expanded="${openGuide === s.id}">How to work with it</button>
                  ${s.status === "stopped" || s.status === "error"
                    ? `<button data-act="start" data-id="${esc(s.id)}">Start</button><button class="ghost" data-act="remove" data-id="${esc(s.id)}" data-name="${esc(s.name)}" title="Remove">Remove</button>`
                    : `<button data-act="stop" data-id="${esc(s.id)}" ${s.status !== "running" ? "disabled" : ""}>Stop</button>`}
                </td>
              </tr>
              ${openGuide === s.id ? `<tr class="guide-row"><td colspan="5"><div class="guide" id="guide-${esc(s.id)}"><div class="muted">Loading…</div></div></td></tr>` : ""}`).join("")}
          </tbody>
        </table>` : `<div class="empty">No sandboxes yet. <a href="#/new">Create one now</a>.</div>`}
      </div>`;

    $view.querySelectorAll("button[data-act]").forEach((b) =>
      b.addEventListener("click", () => {
        const { act, id, name } = b.dataset;
        if (act === "remove" && !confirm(`Remove sandbox "${name}"? The project folder is kept.`)) return;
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
      <h1>New sandbox</h1>
      <p class="lede">The agent only sees the project folder you choose. Network access goes through the proxy and is limited to the allowed domains.</p>
      <div class="panel"><div class="panel-body">
        <form class="grid" id="create">
          <div class="field">
            <span class="field-label">Project</span>
            <div class="segmented" role="radiogroup" aria-label="Project source">
              <label><input type="radio" name="source" value="folder" checked><span>Local folder</span></label>
              <label><input type="radio" name="source" value="repo"><span>GitHub / GitLab</span></label>
            </div>
            <div id="src-folder" class="field">
              <span class="hint">Mounted into the sandbox. Everything else on your Mac stays invisible.</span>
              <div class="inline"><input type="text" name="projectPath" placeholder="~/projects/…" aria-label="Project folder"><button type="button" id="browse">Browse</button></div>
              <div id="picker"></div>
            </div>
            <div id="src-repo" class="field" hidden>
              <span class="hint">The repository is cloned on your Mac and then mounted like a folder. Your Git credentials stay outside the sandbox.</span>
              <div class="inline">
                <div class="segmented small" role="radiogroup" aria-label="Provider">
                  <label><input type="radio" name="host" value="github" checked><span>GitHub</span></label>
                  <label><input type="radio" name="host" value="gitlab"><span>GitLab</span></label>
                </div>
                <input type="search" id="repo-q" placeholder="Search repositories" aria-label="Search repositories">
              </div>
              <div id="repo-status" class="hint"></div>
              <div id="repo-list" class="picker"></div>
              <input type="text" name="repoUrl" placeholder="or enter a URL: https://… or git@…" aria-label="Repository URL">
              <span class="field-label">Clone into</span>
              <div class="inline"><input type="text" name="cloneDir" aria-label="Target folder for the clone"><button type="button" id="browse-clone">Browse</button></div>
              <div id="clone-picker"></div>
              <div class="target">Will be checked out to <span class="mono" id="clone-target">…</span></div>
            </div>
          </div>
          <div class="field" id="setup" hidden>
            <span class="field-label">Setup</span>
            <div class="segmented" role="radiogroup" aria-label="Setup">
              <label><input type="radio" name="setup" value="file" checked><span>From sbxenv.yaml</span></label>
              <label><input type="radio" name="setup" value="manual"><span>Without the file</span></label>
            </div>
            <div id="env-start" class="field"></div>
          </div>
          <fieldset id="manual">
          <label>Agent
            <div class="agents">
              ${Object.entries(AGENTS).map(([id, a], i) => `
                <label class="agent-card"><input type="radio" name="agent" value="${id}" ${i === 0 ? "checked" : ""}><strong>${a.label}</strong><span>${a.blurb}</span></label>`).join("")}
            </div>
          </label>
          <label>Name <span class="hint">Lowercase letters, digits and hyphens.</span>
            <input type="text" name="name" placeholder="e.g. order-service" required pattern="[a-z0-9][a-z0-9\\-]{1,40}">
          </label>
          <div class="field"><span class="field-label">Secrets</span>
            <span class="hint">The sandbox automatically gets all global secrets${secrets.some((x) => x.scope === "global") ? ": " + secrets.filter((x) => x.scope === "global").map((x) => `<span class="mono">${esc(x.name)}</span>`).join(", ") : ""}. Add secrets for this sandbox only afterwards under "How to work with it".</span>
          </div>
          <details class="field" id="kits">
            <summary>Kits (optional)</summary>
            <span class="hint">Kits add tools and configuration. They can only be chosen now, not changed later. Which sources are allowed is set under <a href="#/kits">Kits</a>.</span>
            <label>Add-on kits <span class="hint">One per line: a registry reference, git+https://… or a local path (~/…), then arguments as name=value. Arguments are not for secrets.</span>
              <textarea name="kits" rows="3" spellcheck="false" placeholder="docker.io/sbx/playwright:1.61.1"></textarea></label>
            <label>Agent kit <span class="hint">Replaces the agent chosen above, e.g. with your own variant of it.</span>
              <input type="text" name="agentKit" placeholder="docker.io/my-org/my-agent:1.0" spellcheck="false"></label>
            <div><button type="button" id="check-kits">Check kits</button></div>
            <div id="kit-results"></div>
          </details>
          <label class="check" id="save-row"><input type="checkbox" name="saveFile"> Save as sbxenv.yaml in the project
            <span class="hint">So that everyone on the project gets the same sandbox. It is then created in the terminal, where sbx asks first.</span></label>
          <label class="check" id="start-row"><input type="checkbox" name="startNow" checked> Start right away</label>
          </fieldset>
          <div id="submit-row"><button class="primary" type="submit" id="submit">Create sandbox</button></div>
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
      if (source() === "repo") loadRepos();
      checkFolder();
    }));

    // --- setup: the project's sbxenv.yaml or the fields below ---
    let env = { exists: false };
    let checks = 0;
    let checkTimer;
    const useFile = () => env.exists && form.setup.value === "file";
    const showSetup = () => {
      document.getElementById("setup").hidden = !env.exists;
      document.getElementById("env-start").hidden = !useFile();
      const manual = document.getElementById("manual");
      manual.hidden = manual.disabled = useFile();
      document.getElementById("submit-row").hidden = useFile();
      const save = document.getElementById("save-row");
      save.hidden = env.exists;
      if (env.exists) form.saveFile.checked = false;
      document.getElementById("start-row").hidden = form.saveFile.checked;
      document.getElementById("submit").textContent =
        (source() === "repo" ? "Clone and create sandbox" : "Create sandbox") + (form.saveFile.checked ? " in Terminal" : "");
    };
    /** Looks for a sbxenv.yaml in the chosen folder. Returns false if a later check has replaced this one. */
    async function checkFolder() {
      clearTimeout(checkTimer);
      const mine = ++checks;
      const dir = pathInput.value.trim();
      // A folder that is still being typed does not exist yet; that is reported on submit.
      const found = source() === "folder" && dir
        ? await api("env-file/check", { method: "POST", body: { dir } }).catch(() => ({ exists: false }))
        : { exists: false };
      if (mine !== checks || !form.isConnected) return false;
      env = found;
      if (env.exists) showEnvStart(document.getElementById("env-start"), dir, env, checkFolder);
      showSetup();
      return true;
    }
    pathInput.addEventListener("input", () => { clearTimeout(checkTimer); checkTimer = setTimeout(checkFolder, 400); });
    form.querySelectorAll("[name=setup], [name=saveFile]").forEach((r) => r.addEventListener("change", showSetup));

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
        if (!p?.connected) { listEl.innerHTML = `<div class="empty">No list available. Enter a URL below.</div>`; return; }
        listEl.innerHTML = `<div class="empty">Loading repositories…</div>`;
        const q = document.getElementById("repo-q").value;
        const repos = await api(`repos?host=${host}&q=${encodeURIComponent(q)}`);
        listEl.innerHTML = repos.map((r) => `
          <button type="button" class="row repo ${r.cloneUrl === form.repoUrl.value ? "selected" : ""}" data-url="${esc(r.cloneUrl)}">
            <span><span class="name">${esc(r.fullName)}</span>${r.private ? ` <span class="pill">Private</span>` : ""}<span class="sub">${esc(r.description ?? "")}</span></span>
            <span class="muted">${since(r.updatedAt)}</span>
          </button>`).join("") || `<div class="empty">No matches</div>`;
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
    document.getElementById("browse-clone").addEventListener("click", () => openPicker(form.cloneDir.value || null, form.cloneDir, document.getElementById("clone-picker")));

    document.getElementById("browse").addEventListener("click", () => openPicker(pathInput.value || null, pathInput, document.getElementById("picker")));
    const agentKit = () => form.agentKit.value.trim();
    document.getElementById("check-kits").addEventListener("click", () => checkKits(
      [...(agentKit() ? [{ kit: agentKit(), wanted: "sandbox" }] : []), ...lines(form.kits.value).map((kit) => ({ kit, wanted: "mixin" }))],
      document.getElementById("kit-results"),
    ));

    form.addEventListener("submit", (e) => {
      e.preventDefault();
      if (useFile()) return;
      const fd = new FormData(form);
      const btn = document.getElementById("submit");
      attempt(async () => {
        let projectPath = fd.get("projectPath");
        if (source() === "repo") {
          if (!fd.get("repoUrl")) throw new Error("Please choose a repository or enter a URL");
          btn.disabled = true;
          btn.textContent = "Cloning…";
          try {
            const clone = await api("repos/clone", { method: "POST", body: { url: fd.get("repoUrl"), name: fd.get("name"), dir: fd.get("cloneDir") } });
            projectPath = clone.path;
            if (clone.reused) toast(`${clone.path} already exists and will be reused`);
          } finally {
            btn.disabled = false;
            showSetup();
          }
        } else if (!projectPath) {
          throw new Error("Please choose a project folder");
        }
        // The file may only now be known: the repository was just cloned, or the check has not finished.
        const known = env.exists;
        if (source() === "repo") {
          form.source.value = "folder";
          pathInput.value = projectPath;
          document.getElementById("src-folder").hidden = false;
          document.getElementById("src-repo").hidden = true;
        }
        btn.disabled = true;
        await checkFolder().finally(() => (btn.disabled = false));
        if (env.exists && !known) {
          toast("This project has a sbxenv.yaml. Choose how to set up the sandbox.");
          return;
        }
        btn.disabled = true;
        if (fd.get("saveFile")) {
          await api("env-file/create", {
            method: "POST",
            body: { dir: projectPath, agent: fd.get("agent"), name: fd.get("name"), kits: lines(fd.get("kits")), agentKit: agentKit() },
          }).finally(() => (btn.disabled = false));
          await checkFolder();
          await openEnv(projectPath, false, document.getElementById("env-start"));
          return;
        }
        const created = await api("sandboxes", {
          method: "POST",
          body: { agent: fd.get("agent"), projectPath, name: fd.get("name"), secrets: fd.getAll("secrets"), startNow: fd.get("startNow") === "on", kits: lines(fd.get("kits")), agentKit: agentKit() },
        }).finally(() => (btn.disabled = false));
        openGuide = created.id;
        location.hash = "#/sandboxes";
        toast("Sandbox created");
      });
    });

    const preset = new URLSearchParams(location.hash.split("?")[1] ?? "").get("dir");
    if (preset) {
      pathInput.value = preset;
      suggestName(preset);
      await checkFolder();
    }
  },

  async secrets() {
    const [list, sandboxes] = await Promise.all([api("secrets"), api("sandboxes")]);
    const preset = new URLSearchParams(location.hash.split("?")[1] ?? "").get("scope") ?? "global";
    const nameOf = (sc) => sandboxes.find((x) => x.id === sc)?.name ?? sc;
    const scopeLabel = (sc) => (sc === "global" ? `<span class="pill">All sandboxes</span>` : `<span class="tag">${esc(nameOf(sc))} only</span>`);
    $view.innerHTML = `
      <h1>Secrets</h1>
      <p class="lede">API keys and tokens never leave your Mac. The sandbox only sees a placeholder, which the proxy replaces when calling the configured hosts.</p>
      <div class="callout info">
        <strong>Global or per sandbox?</strong> Every sandbox gets the global secrets, new ones included. A secret for one sandbox
        goes to that sandbox only. That suits, for example, a project token that other agents shouldn't see.
        The sandbox must already exist.
      </div>
      <div class="panel">
        ${list.length ? `<table>
          <thead><tr><th>Name</th><th>Applies to</th><th>Value</th><th>Only sent to hosts</th><th></th></tr></thead>
          <tbody>${list.map((s) => `
            <tr>
              <td class="mono name">${esc(s.name)}</td>
              <td>${scopeLabel(s.scope)}</td>
              <td class="mono muted">${esc(s.hint)}</td>
              <td class="mono">${esc(s.hosts.join(", ") || "–")}</td>
              <td class="actions"><button class="ghost" data-del="${esc(s.name)}" data-scope="${esc(s.scope)}">Delete</button></td>
            </tr>`).join("")}</tbody>
        </table>` : `<div class="empty">No secrets yet.</div>`}
      </div>
      <div class="panel"><div class="panel-body">
        <h2>Add or replace a secret</h2>
        <form class="grid" id="add">
          <label>Applies to
            <select name="scope">
              <option value="global">All sandboxes (global)</option>
              ${sandboxes.map((sb) => `<option value="${esc(sb.id)}" ${sb.id === preset ? "selected" : ""}>Sandbox ${esc(sb.name)} only</option>`).join("")}
            </select>
          </label>
          <label>Name <span class="hint">An environment variable like NEXUS_TOKEN, or a known service like anthropic, openai, github (then without hosts).</span>
            <input type="text" name="name" placeholder="NEXUS_TOKEN" required autocomplete="off"></label>
          <label>Value <input type="password" name="value" required autocomplete="new-password"></label>
          <label>Hosts <span class="hint">Comma-separated. The proxy injects the value only for these hosts.</span><input type="text" name="hosts" placeholder="nexus.intern.example"></label>
          <div><button class="primary" type="submit">Save</button></div>
        </form>
      </div></div>`;

    $view.querySelectorAll("[data-del]").forEach((b) => b.addEventListener("click", () => {
      const { del, scope } = b.dataset;
      if (!confirm(`Delete secret ${del} (${scope === "global" ? "all sandboxes" : nameOf(scope) + " only"})?`)) return;
      attempt(async () => {
        await api(`secrets/${encodeURIComponent(del)}?scope=${encodeURIComponent(scope)}`, { method: "DELETE" });
        guideCache.clear();
        await views.secrets();
      }, "Secret deleted");
    }));
    document.getElementById("add").addEventListener("submit", (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      attempt(async () => {
        await api(`secrets/${encodeURIComponent(fd.get("name"))}`, { method: "PUT", body: { value: fd.get("value"), hosts: fd.get("hosts"), scope: fd.get("scope") } });
        guideCache.clear();
        await views.secrets();
      }, "Secret saved");
    });
  },

  async domains() {
    const list = await api("domains");
    $view.innerHTML = `
      <h1>Allowed domains</h1>
      <p class="lede">The proxy blocks everything not listed here. The default domains are what the agents need to work.</p>
      <div class="panel">
        <form class="toolbar" id="add">
          <input type="text" name="domain" placeholder="example.com or *.example.com" required class="grow2">
          <input type="text" name="note" placeholder="Note (optional)" class="grow1">
          <button class="primary" type="submit">Add</button>
        </form>
        <table>
          <thead><tr><th>Domain</th><th>Note</th><th>Source</th><th></th></tr></thead>
          <tbody>${list.map((d) => `
            <tr>
              <td class="mono name">${esc(d.domain)}</td>
              <td class="muted">${esc(d.note ?? "")}</td>
              <td>${d.builtin ? `<span class="pill">Default</span>` : `<span class="tag">Custom</span>`}</td>
              <td class="actions">${d.builtin ? "" : `<button class="ghost" data-del="${esc(d.domain)}">Remove</button>`}</td>
            </tr>`).join("")}</tbody>
        </table>
      </div>`;

    $view.querySelectorAll("[data-del]").forEach((b) => b.addEventListener("click", () =>
      attempt(async () => { await api(`domains/${encodeURIComponent(b.dataset.del)}`, { method: "DELETE" }); await views.domains(); }, "Domain removed")));
    document.getElementById("add").addEventListener("submit", (e) => {
      e.preventDefault();
      const fd = new FormData(e.target);
      attempt(async () => { await api("domains", { method: "POST", body: { domain: fd.get("domain"), note: fd.get("note") } }); await views.domains(); }, "Domain allowed");
    });
  },

  async network() {
    const onlyBlocked = sessionStorage.getItem("onlyBlocked") === "1";
    const events = await api(`network-log?limit=200${onlyBlocked ? "&blocked=1" : ""}`);
    $view.innerHTML = `
      <h1>Network log</h1>
      <p class="lede">What the agents tried to reach outside. You can allow a blocked request with one click.</p>
      <div class="panel">
        <div class="toolbar">
          <label class="check"><input type="checkbox" id="only-blocked" ${onlyBlocked ? "checked" : ""}> Blocked only</label>
          <span class="muted push">${events.length} entries</span>
          <button id="refresh">Refresh</button>
        </div>
        ${events.length ? `<table>
          <thead><tr><th>Time</th><th>Sandbox</th><th>Target</th><th>Result</th><th></th></tr></thead>
          <tbody>${events.map((e) => `
            <tr>
              <td class="mono muted">${clock(e.time)}</td>
              <td>${esc(e.sandboxName)}</td>
              <td><span class="mono"><span class="muted">${esc(e.method)}</span> ${esc(e.host)}</span><span class="sub mono">${esc(e.path)}</span></td>
              <td><span class="pill ${esc(e.action)}">${e.action === "blocked" ? "Blocked" : "Allowed"}</span>${e.reason ? `<span class="sub">${esc(e.reason)}</span>` : ""}</td>
              <td class="actions">${e.action === "blocked" && !/^\d/.test(e.host) ? `<button data-allow="${esc(e.host)}">Allow</button>` : ""}</td>
            </tr>`).join("")}</tbody>
        </table>` : `<div class="empty">No entries.</div>`}
      </div>`;

    document.getElementById("only-blocked").addEventListener("change", (e) => {
      sessionStorage.setItem("onlyBlocked", e.target.checked ? "1" : "0");
      views.network();
    });
    document.getElementById("refresh").addEventListener("click", () => views.network());
    $view.querySelectorAll("[data-allow]").forEach((b) => b.addEventListener("click", () => {
      if (!confirm(`Allow ${b.dataset.allow} for all sandboxes?`)) return;
      attempt(() => api("domains", { method: "POST", body: { domain: b.dataset.allow, note: "allowed from the network log" } }), `${b.dataset.allow} allowed`);
    }));
  },

  async kits() {
    const list = await api("kit-settings");
    const get = (key) => list.find((x) => x.key === key);
    const FIELDS = [
      { key: "kit.allowedSources", label: "Allowed sources", hint: "One prefix per line, e.g. ghcr.io/my-org/ or github.com/my-org/. Kits from anywhere else are refused. * allows every remote source.",
        input: (v) => `<textarea rows="4" spellcheck="false">${esc(v.join("\n"))}</textarea>`, read: (el) => lines(el.value),
        warn: (v) => v.includes("*") && "This allows kits from any remote source. Kits run code in the sandbox and can open network access. Continue?" },
      { key: "kit.allowLocalKits", label: "Allow local kits", hint: "Kits from folders and ZIP files on this computer.", bool: true },
      { key: "kit.requireSignature", label: "Require a signature", hint: "Only kits signed by a trusted signer. sbx refuses all others.", bool: true,
        warn: (v) => !v && "Kits will no longer need a trusted signature. Continue?" },
      { key: "kit.trustedSigners", label: "Trusted signers", hint: "JSON list of {\"key\": \"/path/cosign.pub\"} or {\"identity\": \"…\", \"issuer\": \"…\"}. Only takes effect together with Require a signature.",
        input: (v) => `<textarea rows="5" spellcheck="false">${esc(JSON.stringify(v, null, 2))}</textarea>`,
        read: (el) => { try { return JSON.parse(el.value); } catch { throw new Error("Trusted signers: this is not valid JSON"); } } },
      { key: "platform.images.registryMirror", label: "Registry mirror", hint: "Used instead of Docker Hub for images and kits, without https://. Empty means no mirror.",
        input: (v) => `<input type="text" value="${esc(v)}" placeholder="registry.example.com/docker-remote" spellcheck="false">`, read: (el) => el.value.trim() },
    ].filter((f) => get(f.key));

    $view.innerHTML = `
      <h1>Kits</h1>
      <p class="lede">Kits add tools to a sandbox or bring a whole agent. These sbx settings decide which kits may be used. They apply to every sandbox you create, also from the command line.</p>
      <div class="callout info">Teams that limit where kits may come from set the allowed sources here. If an administrator manages sbx, sbx refuses changes that go against their policy.</div>
      <div class="panel">
        ${FIELDS.map((f) => {
          const s = get(f.key);
          return `<form class="group" data-key="${esc(f.key)}">
            <div class="group-main field">
              <label>${f.label} <span class="hint">${esc(f.hint)}</span>${f.bool ? "" : f.input(s.value)}</label>
              <div class="setting-foot">
                ${f.bool ? "" : `<button type="submit">Save</button>`}
                ${s.source === "default" ? `<span class="muted">sbx default</span>` : `<span class="tag">Set by: ${esc(s.source)}</span><button type="button" class="ghost" data-reset>Reset to default</button>`}
                <span class="mono muted push">${esc(f.key)}</span>
              </div>
            </div>
            ${f.bool ? `<label class="toggle"><input type="checkbox" aria-label="${f.label}" ${s.value ? "checked" : ""}><span></span></label>` : ""}
          </form>`;
        }).join("")}
      </div>
      <div class="panel"><div class="panel-body">
        <h2>Check a kit</h2>
        <form class="inline" id="check"><input type="text" name="kit" placeholder="docker.io/sbx/playwright:1.61.1" required spellcheck="false" aria-label="Kit"><button type="submit">Check</button></form>
        <div id="check-result"></div>
      </div></div>`;

    for (const f of FIELDS) {
      const form = $view.querySelector(`[data-key="${f.key}"]`);
      const path = `kit-settings/${encodeURIComponent(f.key)}`;
      const reset = () => attempt(async () => { await api(path, { method: "DELETE" }); await views.kits(); }, "Reset to the sbx default");
      const save = (value) => {
        const warning = f.warn?.(value);
        if (warning && !confirm(warning)) return views.kits();
        // An empty mirror is the default; sbx has no other way to say "none".
        if (value === "") return reset();
        // Redraw after a refused switch, so that it shows the real state again.
        return attempt(async () => {
          try { await api(path, { method: "PUT", body: { value } }); } catch (e) { if (f.bool) await views.kits(); throw e; }
          await views.kits();
        }, "Saved");
      };
      form.addEventListener("submit", (e) => {
        e.preventDefault();
        if (!f.bool) attempt(async () => { await save(f.read(form.querySelector("textarea, input"))); });
      });
      if (f.bool) form.querySelector("input").addEventListener("change", (e) => save(e.target.checked));
      form.querySelector("[data-reset]")?.addEventListener("click", reset);
    }
    document.getElementById("check").addEventListener("submit", (e) => {
      e.preventDefault();
      const box = document.getElementById("check-result");
      const kit = e.target.kit.value.trim();
      checkKits([{ kit }], box);
    });
  },

  async env() {
    const start = new URLSearchParams(location.hash.split("?")[1] ?? "").get("dir") ?? sessionStorage.getItem("envDir") ?? "";
    $view.innerHTML = `
      <h1>Environment file</h1>
      <p class="lede">A <span class="mono">sbxenv.yaml</span> in the project folder describes its sandbox: agent, kits, extra folders, ports. Commit it, and everyone on the project gets the same sandbox.</p>
      <div class="panel"><div class="panel-body">
        <form class="field" id="open"><span class="field-label">Project folder</span>
          <div class="inline"><input type="text" name="dir" value="${esc(start)}" placeholder="~/projects/…" aria-label="Project folder" required><button type="button" id="browse">Browse</button><button class="primary" type="submit">Open</button></div>
          <div id="picker"></div>
        </form>
      </div></div>
      <div id="editor"></div>`;
    const form = document.getElementById("open");
    document.getElementById("browse").addEventListener("click", () => openPicker(form.dir.value || null, form.dir, document.getElementById("picker")));
    const load = () => attempt(async () => {
      const dir = form.dir.value.trim();
      showEditor(dir, await api(`env-file?dir=${encodeURIComponent(dir)}`));
      sessionStorage.setItem("envDir", dir);
    });
    form.addEventListener("submit", (e) => { e.preventDefault(); load(); });

    function showEditor(dir, file) {
      let saved = file.exists ? file.content : null;
      document.getElementById("editor").innerHTML = `
        <div class="callout"><strong>This file can run commands on your computer.</strong> Its <span class="mono">lifecycle</span> section and some secrets
          run outside the sandbox. An agent that can write to the folder can also change the file. Read the plan before you confirm it in the terminal.</div>
        <div class="panel"><div class="panel-body field">
          <span class="mono muted">${esc(file.path)}${file.exists ? "" : " (new)"}</span>
          <textarea id="content" class="code" rows="20" spellcheck="false" aria-label="sbxenv.yaml">${esc(file.exists ? file.content : file.template)}</textarea>
          <div class="inline"><button type="button" class="primary" id="save">Save and check</button><button type="button" id="reload">Reload</button></div>
          <pre id="plan" class="plan" hidden></pre>
        </div></div>
        <div class="panel" id="apply" ${file.exists ? "" : "hidden"}><div class="panel-body field">
          <h2>Create or start the sandbox</h2>
          <span class="hint">Shows first what the file sets up. If the sandbox already exists, it also shows which changes are not active in it yet.</span>
          <div><button type="button" class="primary" id="run">Continue</button></div>
        </div></div>`;
      const content = document.getElementById("content");
      document.getElementById("save").addEventListener("click", () => attempt(async () => {
        const f = await api("env-file", { method: "PUT", body: { dir, content: content.value, previous: saved } });
        saved = f.content;
        const plan = await api("env-file/plan", { method: "POST", body: { dir } });
        const box = document.getElementById("plan");
        box.hidden = false;
        box.classList.toggle("bad", !plan.ok);
        box.textContent = plan.text;
        document.getElementById("apply").hidden = !plan.ok;
        toast(plan.ok ? "Saved. sbx accepts the file." : "Saved, but sbx reports a problem.", !plan.ok);
      }));
      document.getElementById("reload").addEventListener("click", () => {
        if (content.value !== (saved ?? file.template) && !confirm("Discard your changes?")) return;
        load();
      });
      document.getElementById("run").addEventListener("click", () => attempt(async () => {
        if (content.value !== saved) throw new Error("Save your changes first");
        location.hash = `#/new?dir=${encodeURIComponent(dir)}`;
      }));
    }
    if (start) await load();
  },

  async mcp() {
    const m = await api("mcp");
    const managed = m.managedBy;
    $view.innerHTML = `
      <h1>IntelliJ MCP</h1>
      <p class="lede">Gives agents in the sandbox access to your IDE: search, inspections, refactorings. Tools that run code directly on your Mac are blocked, because they would bypass the sandbox.</p>
      ${m.unfilteredRegistered ? `
        <div class="callout">
          <strong>The unfiltered IDE access "idea" is still registered.</strong> Through it, agents could reach the terminal and run configurations.
          New sandboxes don't get it, but it is still better to remove it. sbx also cannot load it together with "idea-safe".
          <div class="callout-actions"><button id="rm-unfiltered" class="danger">Remove "idea"</button></div>
        </div>` : ""}
      ${managed ? `
        <div class="callout info"><strong>Managed by the ${esc(managed.name)}.</strong> ${esc(managed.note)}
          ${m.enabled ? `<span class="sub">New sandboxes get the filtered access "idea-safe" automatically. For a sandbox that is already running: <span class="mono">sbx mcp load idea-safe --sandbox &lt;name&gt;</span></span>` : ""}
        </div>` : ""}
      <div class="panel"><div class="group">
        <div class="group-main">
          <strong>${managed ? `Filtered IDE access ${m.enabled ? "set up" : "not set up"}` : "IDE integration active"}</strong>
          <p>${managed ? "The plugin checks every call and limits it to the calling sandbox's project folder." : "The proxy forwards MCP calls to IntelliJ and filters out the blocked tools."}</p>
          ${managed
            ? `<span class="mono muted">${esc(m.ideEndpoint)}</span>`
            : `<div class="inline narrow"><input type="url" id="endpoint" value="${esc(m.ideEndpoint)}"><button id="save-endpoint">Save</button></div>`}
        </div>
        ${managed ? `<span class="pill ${m.enabled ? "running" : ""}">${m.enabled ? "Active" : "Off"}</span>` : `<label class="toggle"><input type="checkbox" id="enabled" ${m.enabled ? "checked" : ""}><span></span></label>`}
      </div></div>
      <div class="panel ${m.enabled || managed ? "" : "is-disabled"}">
        ${m.groups.map((g) => `
          <div class="group">
            <div class="group-main">
              <strong>${esc(g.label)}</strong>${g.risky ? `<span class="risk">Bypasses the sandbox</span>` : ""}
              <p>${esc(g.description)}</p>
              <div class="tools">${g.tools.map((t) => `<code>${esc(t)}</code>`).join("")}</div>
            </div>
            ${managed
              ? `<span class="pill ${g.allowed ? "allowed" : "blocked"}">${g.allowed ? "Allowed" : "Blocked"}</span>`
              : `<label class="toggle" title="${g.allowed ? "Allowed" : "Blocked"}"><input type="checkbox" data-group="${esc(g.id)}" data-risky="${g.risky}" ${g.allowed ? "checked" : ""}><span></span></label>`}
          </div>`).join("")}
      </div>`;

    document.getElementById("rm-unfiltered")?.addEventListener("click", () => {
      if (!confirm("Remove the unfiltered IDE access \"idea\" from sbx? Sandboxes that already loaded it will lose it.")) return;
      attempt(async () => { await api("mcp", { method: "PUT", body: { removeUnfiltered: true } }); await views.mcp(); }, "\"idea\" removed");
    });
    document.getElementById("enabled")?.addEventListener("change", (e) =>
      attempt(async () => { await api("mcp", { method: "PUT", body: { enabled: e.target.checked } }); await views.mcp(); }));
    document.getElementById("save-endpoint")?.addEventListener("click", () =>
      attempt(() => api("mcp", { method: "PUT", body: { ideEndpoint: document.getElementById("endpoint").value } }), "Address saved"));
    $view.querySelectorAll("[data-group]").forEach((cb) => cb.addEventListener("change", () => {
      if (cb.checked && cb.dataset.risky === "true" && !confirm("This tool runs code outside the sandbox. The agent could use it to reach your secrets and files. Allow it anyway?")) {
        cb.checked = false;
        return;
      }
      attempt(() => api("mcp", { method: "PUT", body: { groups: [{ id: cb.dataset.group, allowed: cb.checked }] } }), cb.checked ? "Allowed" : "Blocked");
    }));
  },
};

// ---------- router ----------
function renderLogin() {
  $view.innerHTML = `
    <div class="login panel"><div class="panel-body">
      <h1>Sign-in required</h1>
      <p class="lede">Open the URL that was shown in the terminal at startup. It contains your access token.</p>
      <form class="inline" id="login"><input type="password" name="token" placeholder="Paste token" required><button class="primary">Sign in</button></form>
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
    if (e.message !== "Not signed in") $view.innerHTML = `<div class="callout">${esc(e.message)}</div>`;
  }
}

async function boot() {
  if (!token()) return renderLogin();
  try {
    const info = await api("info");
    const sec = info.security;
    // Quiet when nothing matches or sbx is not running; the note says why then.
    const affected = sec?.status === "affected";
    const security = affected || (sec?.status === "unknown" && info.available) ? `<p class="${affected ? "bad" : "warn"}">${affected ? `This sbx version has known vulnerabilities. Upgrade to ${esc(sec.upgradeTo)} or later.` : "Could not check this sbx version for known vulnerabilities."}</p>
      ${affected ? `<details><summary>Show ${sec.advisories.length} CVE${sec.advisories.length === 1 ? "" : "s"} (list reviewed ${esc(sec.reviewed)})</summary>${sec.advisories.map((a) => `<p><a href="https://www.cve.org/CVERecord?id=${encodeURIComponent(a.id)}" target="_blank" rel="noopener noreferrer">${esc(a.id)}</a>: ${esc(a.title)}</p>`).join("")}</details>` : ""}
      <a href="https://docs.docker.com/security/security-announcements/" target="_blank" rel="noopener noreferrer">Docker security announcements</a>` : "";
    document.getElementById("backend-info").innerHTML = `<strong>Backend: ${esc(info.label)} ${esc(info.version ?? "")}</strong>${esc(info.note ?? "")}${security}`;
    route();
  } catch {}
}

window.addEventListener("hashchange", route);
boot();
