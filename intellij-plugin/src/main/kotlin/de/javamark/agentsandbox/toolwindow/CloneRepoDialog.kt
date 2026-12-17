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
import de.javamark.agentsandbox.msg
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
    private val providerNote = JLabel(msg("clone.loading"))
    private var all: List<Repo> = emptyList()
    private var targetTouched = false
    private var settingTarget = false

    val repoUrl get() = url.text.trim()
    val targetPath get() = target.text.trim()

    init {
        title = msg("clone.title")
        setOKButtonText(msg("clone.ok"))
        list.cellRenderer = object : ColoredListCellRenderer<Repo>() {
            override fun customizeCellRenderer(l: JList<out Repo>, r: Repo, index: Int, selected: Boolean, focus: Boolean) {
                append(r.fullName)
                append("  ${r.host}${if (r.private) msg("clone.private") else ""}", SimpleTextAttributes.GRAYED_ATTRIBUTES)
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
        target.addBrowseFolderListener(project, FileChooserDescriptorFactory.createSingleFolderDescriptor().withTitle(msg("clone.targetTitle")))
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
                if (Repos.findTool(tool) == null) { notes += msg("clone.noCli", label, tool); continue }
                runCatching(load).onSuccess { repos += it }.onFailure { notes += msg("clone.loginHint", label, it.message ?: "", tool) }
            }
            ApplicationManager.getApplication().invokeLater {
                all = repos
                filter()
                providerNote.text = if (notes.isEmpty()) msg("clone.found", repos.size) else notes.joinToString(" · ") +
                    msg("clone.manual")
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
        row(msg("clone.url")) { cell(url).columns(COLUMNS_LARGE).align(Align.FILL) }
        row(msg("clone.target")) {
            cell(target).columns(COLUMNS_LARGE).align(Align.FILL)
                .comment(msg("clone.target.comment"))
        }
    }

    override fun getPreferredFocusedComponent(): JComponent = search

    override fun doValidate(): ValidationInfo? {
        runCatching { Repos.checkUrl(url.text) }.onFailure { return ValidationInfo(it.message ?: "", url) }
        runCatching { Repos.checkTarget(target.text) }.onFailure { return ValidationInfo(it.message ?: "", target.textField) }
        return null
    }
}
