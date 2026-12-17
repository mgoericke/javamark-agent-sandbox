package de.javamark.agentsandbox.toolwindow

import com.intellij.ui.components.JBScrollPane
import com.intellij.util.ui.HTMLEditorKitBuilder
import com.intellij.util.ui.JBUI
import javax.swing.JEditorPane

/** The "Guide" tab: the everyday workflow in a few steps, from guide/guide.html. */
object GuidePanel {
    private val HTML: String by lazy {
        GuidePanel::class.java.getResource("/guide/guide.html")?.readText() ?: "<html><body>Guide not found.</body></html>"
    }

    fun create() = JBScrollPane(JEditorPane().apply {
        editorKit = HTMLEditorKitBuilder.simple()
        text = HTML
        isEditable = false
        border = JBUI.Borders.empty(8)
    })
}
