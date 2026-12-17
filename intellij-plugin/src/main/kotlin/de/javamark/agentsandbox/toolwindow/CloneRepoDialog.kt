package de.javamark.agentsandbox.toolwindow

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.TextFieldWithBrowseButton
import com.intellij.openapi.ui.ValidationInfo
import com.intellij.ui.CollectionListModel
import com.intellij.ui.ColoredListCellRenderer
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.SearchTextField
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBList
import com.intellij.ui.components.JBTextField
import com.intellij.ui.dsl.builder.Align
import com.intellij.ui.dsl.builder.COLUMNS_LARGE
import com.intellij.ui.dsl.builder.columns
import com.intellij.ui.dsl.builder.panel
import de.javamark.agentsandbox.sbx.Repo
import de.javamark.agentsandbox.sbx.Repos
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.event.DocumentEvent

/** Pick a repo (GitHub via gh, GitLab via glab) or paste a URL; the target folder is always visible. */
class CloneRepoDialog(private val project: Project?) : DialogWrapper(project) {

    private val url = JBTextField()
    private val target = TextFieldWithBrowseButton()
    private val search = SearchTextField(false)
    private val listModel = CollectionListModel<Repo>()
    private val list = JBList(listModel)
    private val providerNote = JLabel("Lade Repos …")
    private var all: List<Repo> = emptyList()
    private var targetTouched = false
    private var settingTarget = false

    val repoUrl get() = url.text.trim()
    val targetPath get() = target.text.trim()

    init {
        title = "Repo klonen und als Projekt öffnen"
        setOKButtonText("Klonen")
        list.cellRenderer = object : ColoredListCellRenderer<Repo>() {
            override fun customizeCellRenderer(l: JList<out Repo>, r: Repo, index: Int, selected: Boolean, focus: Boolean) {
                append(r.fullName)
                append("  ${r.host}${if (r.private) ", privat" else ""}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
                r.description?.let { append("  $it", SimpleTextAttributes.GRAYED_SMALL_ATTRIBUTES) }
            }
        }
        list.addListSelectionListener { list.selectedValue?.let { url.text = it.cloneUrl } }
        search.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) = filter()
        })
        url.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) {
                if (!targetTouched && url.text.isNotBlank()) setTarget(Repos.defaultParent.resolve(Repos.folderName(url.text)).toString())
            }
        })
        target.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle("Zielordner"))
        target.textField.document.addDocumentListener(object : DocumentAdapter() {
            override fun textChanged(e: DocumentEvent) { if (!settingTarget) targetTouched = true }
        })
        setTarget(Repos.defaultParent.toString() + "/")
        init()
        loadRepos()
    }

    private fun setTarget(text: String) {
        settingTarget = true
        target.text = text
        settingTarget = false
    }

    private fun loadRepos() {
        ApplicationManager.getApplication().executeOnPooledThread {
            val notes = mutableListOf<String>()
            val repos = mutableListOf<Repo>()
            for ((label, tool, load) in listOf(Triple("GitHub", "gh", Repos::listGitHub), Triple("GitLab", "glab", Repos::listGitLab))) {
                if (Repos.findTool(tool) == null) { notes += "$label: $tool-CLI nicht installiert"; continue }
                runCatching(load).onSuccess { repos += it }.onFailure { notes += "$label: ${it.message} (im Terminal: $tool auth login)" }
            }
            ApplicationManager.getApplication().invokeLater {
                all = repos
                filter()
                providerNote.text = if (notes.isEmpty()) "${repos.size} Repos über deine gh/glab-Anmeldung" else notes.joinToString(" · ") +
                    ". Adresse kannst du immer von Hand eingeben."
            }
        }
    }

    private fun filter() {
        val q = search.text.trim().lowercase()
        listModel.replaceAll(all.filter { q.isEmpty() || "${it.fullName} ${it.description ?: ""}".lowercase().contains(q) })
    }

    override fun createCenterPanel(): JComponent = panel {
        row { cell(search).align(Align.FILL) }
        row { scrollCell(list).align(Align.FILL) }.resizableRow()
        row { cell(providerNote) }
        row("Adresse:") { cell(url).columns(COLUMNS_LARGE).align(Align.FILL) }
        row("Wird geklont nach:") {
            cell(target).columns(COLUMNS_LARGE).align(Align.FILL)
                .comment("Auf deinem Mac, mit deinen Git-Zugangsdaten. Die Sandbox sieht später nur diesen Ordner.")
        }
    }

    override fun getPreferredFocusedComponent(): JComponent = search

    override fun doValidate(): ValidationInfo? {
        runCatching { Repos.checkUrl(url.text) }.onFailure { return ValidationInfo(it.message ?: "", url) }
        runCatching { Repos.checkTarget(target.text) }.onFailure { return ValidationInfo(it.message ?: "", target.textField) }
        return null
    }
}
