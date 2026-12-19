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
  if (!SAFE_NAME.test(s.name)) throw new UserError("Invalid sandbox name", 400);
  const mac = process.platform === "darwin";
  const cmd = commands(backendId, s);
  const path = tilde(s.projectPath);
  return {
    steps: [
      {
        id: "agent",
        title: "Work with the agent",
        description: "Opens the agent session in the sandbox and starts the sandbox first if it is stopped. When you end the session, the sandbox and all its files are kept.",
        command: cmd.agent,
        launchable: mac,
      },
      {
        id: "shell",
        title: "Shell inside the sandbox",
        description: "A bash in the same environment, e.g. for builds, tests or git. You see exactly what the agent sees.",
        command: cmd.shell,
        launchable: mac,
      },
      {
        id: "ide",
        title: "Open the project in IntelliJ",
        description: "The project folder lives on your Mac and is mounted into the sandbox. You see the agent's changes in the IDE right away, and the other way round.",
        command: `idea ${sh(path)}`,
        launchable: mac,
      },
    ],
    notes: [
      `The folder ${path} is mounted at the same path inside the sandbox.`,
      "The proxy injects secrets when a request is made. The sandbox only contains placeholders, env included.",
      "Network requests outside the allowed domains end up in the network log.",
    ],
  };
}

/**
 * Creates (or joins) the sandbox of a project's sbxenv.yaml. sbx shows its plan there and asks before it applies it.
 * With [recreate], the name of the existing sandbox, that one is removed first. sbx asks for that too, and if the
 * user declines, nothing after it runs.
 */
export function envRunCommand(dir: string, recreate?: string): string {
  if (/[\x00-\x1f]/.test(dir)) throw new UserError("Invalid folder name");
  if (recreate !== undefined && !SAFE_NAME.test(recreate)) throw new UserError("Invalid sandbox name");
  return `cd ${sh(dir)} && ${recreate ? `sbx stop ${recreate} && sbx env rm && ` : ""}sbx env run`;
}

const osa = (s: string) => `"${s.replace(/\\/g, "\\\\").replace(/"/g, '\\"')}"`;

/** Open a step's command on this Mac: Terminal for agent/shell, IntelliJ for the project. */
export async function launch(step: AccessStep, s: Sandbox): Promise<void> {
  if (process.platform !== "darwin") throw new UserError("Opening directly only works on macOS so far. Please copy the command.", 501);
  try {
    if (step.id === "ide") {
      await run("open", ["-a", process.env.AGENT_SANDBOX_IDE_APP || "IntelliJ IDEA", "--", s.projectPath]);
      return;
    }
    await openTerminal(step.command, step.command.split(" "));
  } catch (e: any) {
    throw openError(e);
  }
}

/** Open a terminal that runs a command from envRunCommand. Returns false where the user has to copy it instead. */
export async function launchEnv(command: string): Promise<boolean> {
  if (process.platform !== "darwin") return false;
  await openTerminal(command, ["/bin/sh", "-c", command]).catch((e) => { throw openError(e); });
  return true;
}

const openError = (e: any) => new UserError(`Could not open: ${String(e?.stderr || e?.message || e).trim().split("\n").pop()}`, 502);

/** Terminal.app types [command] into a shell; Ghostty runs [argv] directly. */
async function openTerminal(command: string, argv: string[]) {
  if ((process.env.AGENT_SANDBOX_TERMINAL || "Terminal").toLowerCase() === "ghostty") {
    await run("open", ["-na", "Ghostty", "--args", "-e", ...argv]);
    return;
  }
  await run("osascript", ["-e", `tell application "Terminal" to do script ${osa(command)}`, "-e", 'tell application "Terminal" to activate']);
}
