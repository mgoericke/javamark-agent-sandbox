package de.javamark.agentsandbox.settings

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.Credentials
import com.intellij.credentialStore.generateServiceName
import com.intellij.ide.passwordSafe.PasswordSafe
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage
import java.security.SecureRandom
import java.util.Base64

@Service(Service.Level.APP)
@State(name = "AgentSandboxSettings", storages = [Storage("agent-sandbox.xml")])
class SandboxSettings : PersistentStateComponent<SandboxSettings.State> {

    class State {
        var mcpEnabled: Boolean = true
        var mcpPort: Int = 64480
        var mcpName: String = "idea-safe"
        var upstreamUrl: String = "http://127.0.0.1:64342/stream"
        var sbxPath: String = ""
        var webUiPort: Int = 7420
        var webUiDir: String = ""
        var nodePath: String = ""
    }

    private var state = State()

    override fun getState(): State = state
    override fun loadState(s: State) { state = s }

    val mcpEnabled get() = state.mcpEnabled
    val mcpPort get() = state.mcpPort
    val mcpName get() = state.mcpName
    val upstreamUrl get() = state.upstreamUrl
    val sbxPath get() = state.sbxPath

    fun mcpUrl() = "http://127.0.0.1:${state.mcpPort}/mcp"

    /** Random bearer token, kept in the IDE's password safe and created on first use. */
    fun token(): String {
        val attrs = CredentialAttributes(generateServiceName("Agent Sandbox", "mcp-token"))
        PasswordSafe.instance.getPassword(attrs)?.takeIf { it.isNotBlank() }?.let { return it }
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        PasswordSafe.instance.set(attrs, Credentials("agent-sandbox", token))
        return token
    }

    companion object {
        fun get(): SandboxSettings = ApplicationManager.getApplication().getService(SandboxSettings::class.java)
    }
}
