import { NotImplementedError, type BackendInfo, type SandboxBackend } from "./types.ts";

/**
 * Placeholder for a real runtime. Every operation throws NotImplementedError
 * until the real adapter is written; info() reports it as not available.
 */
function stubBackend(id: string, label: string, note: string): SandboxBackend {
  const todo = (op: string) => async (): Promise<never> => {
    throw new NotImplementedError(label, op);
  };
  return {
    info: async (): Promise<BackendInfo> => ({ id, label, available: false, note }),
    listSandboxes: todo("listSandboxes"),
    createSandbox: todo("createSandbox"),
    startSandbox: todo("startSandbox"),
    stopSandbox: todo("stopSandbox"),
    removeSandbox: todo("removeSandbox"),
    listSecrets: todo("listSecrets"),
    setSecret: todo("setSecret"),
    removeSecret: todo("removeSecret"),
    listDomains: todo("listDomains"),
    addDomain: todo("addDomain"),
    removeDomain: todo("removeDomain"),
    networkLog: todo("networkLog"),
    inspectKit: todo("inspectKit"),
    listKitSettings: todo("listKitSettings"),
    setKitSetting: todo("setKitSetting"),
    resetKitSetting: todo("resetKitSetting"),
    readEnvFile: todo("readEnvFile"),
    writeEnvFile: todo("writeEnvFile"),
    planEnvFile: todo("planEnvFile"),
    checkEnvStart: todo("checkEnvStart"),
    loadIdeAccess: todo("loadIdeAccess"),
    getMcpSettings: todo("getMcpSettings"),
    updateMcpSettings: todo("updateMcpSettings"),
  };
}

/** Docker sbx (microVM per sandbox): the real adapter lives in sbx.ts. */
export { createSbxBackend } from "./sbx.ts";

/** agentbox on Colima. Fallback if sbx is not an option. */
export const createAgentboxBackend = () =>
  stubBackend("agentbox", "agentbox (Colima)", "Fallback, not connected yet.");
