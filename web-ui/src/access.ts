import { execFile } from "node:child_process";
import { homedir } from "node:os";
import { promisify } from "node:util";
import { UserError, type Sandbox } from "./backend/types.ts";

/**
 * "So arbeitest du damit": the commands to reach a sandbox, per backend.
 * Commands are built only from the sandbox name and project path the backend
 * reports, never from request input, so launching them is safe.
 */

const run = promisify(execFile);

export type StepId = "agent" | "shell" | "ide";

export interface AccessStep {
  id: StepId;
  title: string;
  description: string;
  command: string;
  /** Can the UI open this directly (Terminal / IntelliJ) on this machine? */
  launchable: boolean;
}

export interface AccessGuide {
  steps: AccessStep[];
  notes: string[];
}

const SAFE_NAME = /^[a-z0-9][a-z0-9-]{0,62}$/;
const tilde = (p: string) => (p.startsWith(homedir() + "/") ? "~" + p.slice(homedir().length) : p);
/** Quote for a POSIX shell; paths may contain spaces. */
const sh = (s: string) => (/^[\w@%+=:,./~-]+$/.test(s) ? s : `'${s.replace(/'/g, `'\\''`)}'`);

function commands(backendId: string, s: Sandbox) {
  if (backendId === "agentbox") {
    return { agent: `agentbox attach ${s.name}`, shell: `agentbox shell ${s.name}` };
  }
  // sbx (and the mock, which shows what sbx will look like)
  return { agent: `sbx run --name ${s.name}`, shell: `sbx exec -it ${s.name} bash` };
}

export function accessGuide(backendId: string, s: Sandbox): AccessGuide {
  if (!SAFE_NAME.test(s.name)) throw new UserError("Ungültiger Sandbox-Name", 400);
  const mac = process.platform === "darwin";
  const cmd = commands(backendId, s);
  const path = tilde(s.projectPath);
  return {
    steps: [
      {
        id: "agent",
        title: "Mit dem Agenten arbeiten",
        description: "Öffnet die Agent-Sitzung in der Sandbox und startet sie vorher, falls sie gestoppt ist. Beendest du die Sitzung, bleibt die Sandbox mit allen Dateien erhalten.",
        command: cmd.agent,
        launchable: mac,
      },
      {
        id: "shell",
        title: "Shell in der Sandbox",
        description: "Eine Bash in derselben Umgebung, z. B. für Builds, Tests oder git. Du siehst genau das, was der Agent sieht.",
        command: cmd.shell,
        launchable: mac,
      },
      {
        id: "ide",
        title: "Projekt in IntelliJ öffnen",
        description: "Der Projektordner liegt auf deinem Mac und ist in die Sandbox eingebunden. Änderungen des Agenten siehst du sofort in der IDE, und umgekehrt.",
        command: `idea ${sh(path)}`,
        launchable: mac,
      },
    ],
    notes: [
      `Der Ordner ${path} ist in der Sandbox unter demselben Pfad eingebunden.`,
      "Secrets setzt der Proxy beim Aufruf ein. In der Sandbox stehen nur Platzhalter, auch in env.",
      "Zugriffe ins Netz außerhalb der erlaubten Domains landen im Netzwerk-Log.",
    ],
  };
}

const osa = (s: string) => `"${s.replace(/\\/g, "\\\\").replace(/"/g, '\\"')}"`;

/** Open a step's command on this Mac: Terminal for agent/shell, IntelliJ for the project. */
export async function launch(step: AccessStep, s: Sandbox): Promise<void> {
  if (process.platform !== "darwin") throw new UserError("Direkt öffnen geht bisher nur auf macOS. Befehl bitte kopieren.", 501);
  try {
    if (step.id === "ide") {
      await run("open", ["-a", process.env.AGENT_SANDBOX_IDE_APP || "IntelliJ IDEA", "--", s.projectPath]);
      return;
    }
    const terminal = process.env.AGENT_SANDBOX_TERMINAL || "Terminal";
    if (terminal.toLowerCase() === "ghostty") {
      await run("open", ["-na", "Ghostty", "--args", "-e", ...step.command.split(" ")]);
      return;
    }
    await run("osascript", ["-e", `tell application "Terminal" to do script ${osa(step.command)}`, "-e", 'tell application "Terminal" to activate']);
  } catch (e: any) {
    throw new UserError(`Konnte nicht öffnen: ${String(e?.stderr || e?.message || e).trim().split("\n").pop()}`, 502);
  }
}
