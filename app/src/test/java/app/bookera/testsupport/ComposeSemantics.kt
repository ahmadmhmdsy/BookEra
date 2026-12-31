package app.bookera.testsupport

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.SemanticsPropertyKey

/**
 * Helpers for the T23b accessibility tests: walk the semantics tree and check clickable labels and
 * traversal order the way TalkBack sees them.
 */
fun <T> SemanticsNode.optional(key: SemanticsPropertyKey<T>): T? =
    if (config.contains(key)) config[key] else null

fun SemanticsNode.testTagOrNull(): String? = optional(SemanticsProperties.TestTag)

fun SemanticsNode.textLabel(): String =
    optional(SemanticsProperties.Text).orEmpty().joinToString(" ") { it.text }

fun SemanticsNode.contentDescriptionLabel(): String =
    optional(SemanticsProperties.ContentDescription).orEmpty().joinToString(" ")

fun SemanticsNode.editableTextLabel(): String =
    optional(SemanticsProperties.EditableText)?.text.orEmpty()

/** Text, content description, or text-field content: any of these is a usable TalkBack label. */
fun SemanticsNode.accessibleLabel(): String =
    listOf(textLabel(), contentDescriptionLabel(), editableTextLabel())
        .filter { it.isNotBlank() }
        .joinToString(" ")

/** Depth-first walk in semantics child order. */
fun SemanticsNode.walkSemantics(): List<SemanticsNode> = buildList {
    fun visit(node: SemanticsNode) {
        add(node)
        node.children.forEach(::visit)
    }
    visit(this@walkSemantics)
}

fun SemanticsNode.traversalIndexOrNull(): Float? = optional(SemanticsProperties.TraversalIndex)

fun SemanticsNode.isTraversalGroup(): Boolean = optional(SemanticsProperties.IsTraversalGroup) == true

fun SemanticsNode.containsSemanticsTag(tag: String): Boolean =
    walkSemantics().any { it.testTagOrNull() == tag }

// SemanticsNode wrappers are recreated when the tree is walked, so compare stable layout-node ids.
fun SemanticsNode.containsNode(target: SemanticsNode): Boolean =
    walkSemantics().any { it.id == target.id }

/**
 * The nearest accessibility traversal group that contains [tag] and carries an explicit order.
 * Compose only honours `traversalIndex` from nodes that end up in the accessibility traversal
 * list, so the containers in the app set `isTraversalGroup = true` alongside the index.
 */
fun SemanticsNode.orderedTraversalGroupFor(tag: String): SemanticsNode =
    walkSemantics().first { node ->
        node.isTraversalGroup() &&
            node.traversalIndexOrNull() != null &&
            node.containsSemanticsTag(tag)
    }

/**
 * The traversal index that applies to this node: its own, or the nearest ancestor's. Compose sorts
 * accessibility children by traversalIndex in the platform accessibility tree; SemanticsNode
 * .children itself stays in layout order, so tests check the index the node inherits.
 */
fun SemanticsNode.effectiveTraversalIndex(): Float? {
    var node: SemanticsNode? = this
    while (node != null) {
        node.traversalIndexOrNull()?.let { return it }
        node = node.parent
    }
    return null
}

fun SemanticsNode.isClickable(): Boolean =
    config.contains(SemanticsActions.OnClick) || config.contains(SemanticsActions.OnLongClick)

/** All nodes in the tree that expose a click or long-click action. */
fun SemanticsNode.clickableNodes(): List<SemanticsNode> =
    walkSemantics().filter { it.isClickable() }
