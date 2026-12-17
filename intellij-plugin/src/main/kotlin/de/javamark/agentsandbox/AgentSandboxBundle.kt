package de.javamark.agentsandbox

import com.intellij.DynamicBundle
import org.jetbrains.annotations.Nls
import org.jetbrains.annotations.NonNls
import org.jetbrains.annotations.PropertyKey

@NonNls
private const val BUNDLE = "messages.AgentSandboxBundle"

/** All user-facing text lives in messages/AgentSandboxBundle.properties. */
object AgentSandboxBundle : DynamicBundle(BUNDLE)

@Nls
fun msg(@PropertyKey(resourceBundle = BUNDLE) key: String, vararg params: Any): String =
    AgentSandboxBundle.getMessage(key, *params)
