/* <copyright> 
 * Copyright (c) 2025, Janusch Rentenatus. This program and the accompanying materials are made available under the
 * terms of the Eclipse Public License v2.0 which accompanies this distribution, and is available at
 * http://www.eclipse.org/legal/epl-v20.html
 * </copyright>
 */
package de.jare.tree.ui;

import de.jare.jsoncasted.lang.JsonTerms;
import de.jare.tree.settings.WoodSettings;
import de.jare.jsoncasted.editor.core.EditNode;
import de.jare.jsoncasted.editor.core.EditNodeAbstract;
import de.jare.jsoncasted.editor.core.EditNodeObject;
import de.jare.jsoncasted.editor.core.EditNodeProperty;
import de.jare.jsoncasted.editor.core.EditNodePropertyArr;
import de.jare.jsoncasted.editor.core.EditStatus;
import de.jare.jsoncasted.editor.core.EditStringEvaluator;
import de.jare.jsoncasted.editor.core.ParseState;
import de.jare.jsoncasted.model.descriptor.JsonFieldDescriptor;
import de.jare.jsoncasted.model.descriptor.JsonTypeDescriptor;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.util.Map;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreeCellRenderer;

public class JsonJackTreeCellRenderer implements TreeCellRenderer {

    /** Fallback link color (turquoise) for reference stubs when the theme defines no {@code fore.link}. */
    private static final Color LINK_COLOR = new Color(0x17, 0xA2, 0xB8);

    /**
     * Cross-file/cross-bundle link resolver (syn::id targets that live outside the rendered tree),
     * wired by the dependencies controller from the session bundle ({@code EditBundle::resolveLink}).
     * Null when no bundle is open - tree-local links still resolve via the tree's own linking set.
     */
    public static volatile java.util.function.Function<String, EditNodeAbstract> CROSS_LINK_RESOLVER;


    // The row background of an unselected signal row: the tree background on the left end of the row, the
    // signal color blended with 32% into the tree background on the right end (paintComponent below). The
    // signal is the parse status in edit mode, the diff mark in diff mode; selected rows keep the inverted
    // selection bar - the gradient never fights it.
    private Color gradientLeft;
    private Color gradientRight;

    private final JPanel panel = new JPanel(new BorderLayout()) {
        @Override
        protected void paintComponent(java.awt.Graphics g) {
            if (gradientLeft != null && gradientRight != null) {
                final java.awt.Graphics2D g2 = (java.awt.Graphics2D) g;
                g2.setPaint(new java.awt.GradientPaint(0f, 0f, gradientLeft, getWidth(), 0f, gradientRight));
                g2.fillRect(0, 0, getWidth(), getHeight());
            } else {
                super.paintComponent(g);
            }
        }
    };
    private final JPanel labels = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
    private final JLabel editLabel = new JLabel();
    private final JLabel infoLabel = new JLabel();

    public JsonJackTreeCellRenderer() {
        panel.setBorder(BorderFactory.createEmptyBorder(0, 2, 0, 2));
        labels.setOpaque(false);
        labels.add(editLabel);
        labels.add(infoLabel);
        panel.add(labels, BorderLayout.WEST);

        editLabel.setOpaque(false);
        infoLabel.setOpaque(false);
    }

    @Override
    public Component getTreeCellRendererComponent(
            JTree tree, Object value, boolean selected,
            boolean expanded, boolean leaf, int row, boolean hasFocus) {

        EditNode data = null;
        if (value instanceof DefaultMutableTreeNode dmtn
                && dmtn.getUserObject() instanceof EditNode d) {
            data = d;
        }

        // the mode signal of this tree: no marks map = edit mode (type and parse status colors show), a map =
        // diff mode (neutral base, only the diff colors show, concept docs/concepts/tree-diff-view.md)
        final Map<EditNodeAbstract, DiffMark> treeDiffMarks = diffMarksOfTree(tree);
        final DiffMark mark = data instanceof EditNodeAbstract
                && treeDiffMarks != null ? treeDiffMarks.get(data) : null;
        final boolean stale = mark != null
                && mark.getMerkleHashAtDiff() != ((EditNodeAbstract) data).getMerkleHash();

        // Accessibility: a text prefix in front of the cell text as a second, color independent signal for
        // color-blind users - parse status in edit mode ([!] error, [?] warning), diff mark in diff mode
        // ([+] add, [-] remove, [~] modify, [\u2192] move, [\u2195] reorder, [!!] conflict, [*] stale, [\u2713] taken).
        String prefix = "";
        if (treeDiffMarks == null) {
            if (data != null && data.getEditStatus() == EditStatus.ERROR) {
                prefix = "[!] ";
            } else if (data != null && data.getEditStatus() == EditStatus.WARNING) {
                prefix = "[?] ";
            }
        } else if (mark != null) {
            prefix = prefixOf(mark, stale);
        }

        String rowLink = null;
        if (data != null) {
            // editString (annotation concept): when the object's type declares a display template, the row shows
            // the formatted template (e.g. the typeName of a describedTypes entry) instead of the bare member key.
            String label = data.getName();
            if (data instanceof EditNodeObject objNode) {
                // displayTemplateOf also unwraps JsonInstance<elementType> map value types (e.g. describedTypes
                // entries use the editString of JsonTypeDescriptor)
                final String template = EditStringEvaluator.displayTemplateOf(objNode);
                if (template != null && !template.isBlank()) {
                    label = EditStringEvaluator.displayText(objNode);
                } else if (objNode.getMintedDisplay() != null && !objNode.getMintedDisplay().isBlank()) {
                    // no template (e.g. a stash snapshot without live type): fall back to the display text
                    // minted at copy time
                    label = objNode.getMintedDisplay();
                }
                // a link reference stub shows its target next to the label (-> syn::id), with the
                // resolved display text of the target in front of the arrow
                if (objNode.getLinkTarget() != null && !objNode.getLinkTarget().isEmpty()) {
                    label = label + " " + targetDisplayText(tree, objNode.getLinkTarget())
                            + " \u2192 " + objNode.getLinkTarget();
                }
            }
            editLabel.setText(prefix + label);
            infoLabel.setText(data.rightString() + " ");
            // a link leaf under a plain property has no own row (compacted by JackTreeModel):
            // the property row shows the link target on the right side, in the link color,
            // with the resolved display text of the target in front of the arrow
            rowLink = linkTargetOfPropertyRow(data);
            if (rowLink != null) {
                infoLabel.setText(data.rightString() + " " + targetDisplayText(tree, rowLink)
                        + " \u2192 " + rowLink + " ");
            }
        } else {
            editLabel.setText(String.valueOf(value));
            infoLabel.setText(" ");
        }

        // The label color of the not-selected row - the type key color in edit mode (overlaid by the status
        // color at WARNING/ERROR - but only in edit mode: a tree in diff mode shows ONLY the diff colors, a
        // parse red would read as a REMOVE mark), the diff mark color in diff mode (stale -> edited, taken ->
        // disabled). The SIGNAL part of it - the status color in edit mode, the mark color in diff mode - is
        // the special color: a selected special row INVERTS its spec, the special color becomes the bar
        // background and the row background the text color. The type key colors alone are the normal text
        // colors, not a signal - they keep the usual selection bar; a stateless root carries nothing special.
        Color special = null;
        Color plain = null;
        if (treeDiffMarks == null) {
            if (data != null) {
                plain = WoodSettings.INSTANCE.getShownTheme().getColor(
                        WoodSettings.INSTANCE.getColorPrefix() + data.getTypeKey());
                // link reference stubs (|linkTarget with syn::id) are a signal in the link color:
                // text color plus selection bar inversion and background gradient, like error/warning
                if (data instanceof EditNodeObject linkObj && linkObj.getLinkTarget() != null
                        && !linkObj.getLinkTarget().isEmpty()) {
                    final Color linkColor = WoodSettings.INSTANCE.getShownTheme().getColor(
                            WoodSettings.INSTANCE.getColorPrefix() + "fore.link");
                    plain = linkColor != null ? linkColor : LINK_COLOR;
                    special = plain;
                }
                // the status color overlays the type key color - but only in edit mode: a tree in diff mode
                // shows ONLY the diff colors, a parse red would read as a REMOVE mark.
                if (data.getEditStatus() == EditStatus.ERROR || data.getEditStatus() == EditStatus.WARNING) {
                    final Color statusColor = WoodSettings.INSTANCE.getShownTheme().getColor(
                            WoodSettings.INSTANCE.getColorPrefix() + "fore." + data.getEditStatus().getLiteral());
                    if (statusColor != null) {
                        plain = statusColor;
                        special = statusColor;
                    }
                }
                // F6 (dependent-models.md §11): a described type entry whose origin field is EXTERNAL or
                // DEEP_EXTERNAL (an imported clone) is a signal row in the link color, like a link stub.
                // Last priority: an error/warning status above already claimed the special color and wins.
                if (special == null && data instanceof EditNodeObject originEntry && hasExternalOrigin(originEntry)) {
                    final Color linkColor = WoodSettings.INSTANCE.getShownTheme().getColor(
                            WoodSettings.INSTANCE.getColorPrefix() + "fore.link");
                    plain = linkColor != null ? linkColor : LINK_COLOR;
                    special = plain;
                }
                // a compacted link leaf (property row with inline link target) is a signal row in the
                // link color - but only as LAST priority: an error/warning status already claimed
                // the special color above and wins; in diff mode the diff mark owns it (else-branch)
                if (special == null && rowLink != null) {
                    final Color linkColor = WoodSettings.INSTANCE.getShownTheme().getColor(
                            WoodSettings.INSTANCE.getColorPrefix() + "fore.link");
                    special = linkColor != null ? linkColor : LINK_COLOR;
                }
            }
        } else if (mark != null) {
            if (mark.isTaken()) {
                plain = UIManager.getColor("Label.disabledForeground");
                special = plain;
            } else {
                final DiffMark.MarkType type = stale ? DiffMark.MarkType.EDITED : mark.getType();
                special = WoodSettings.INSTANCE.getShownTheme().getColor(
                        WoodSettings.INSTANCE.getColorPrefix() + type.getThemeKey());
                plain = special;
            }
        }

        // the selection bar: a special row paints it itself, inverted; a row without special color stays
        // transparent and lets the look and feel paint its usual bar - FlatLaf's rounded, focus aware one
        Color bg, fg;
        gradientLeft = null;
        gradientRight = null;
        if (selected && special != null) {
            bg = special;
            fg = tree.getBackground();
            panel.setOpaque(true);
        } else if (selected) {
            bg = null;
            fg = UIManager.getColor("Tree.selectionForeground");
            panel.setOpaque(false);
        } else {
            bg = tree.getBackground();
            fg = plain != null ? plain : tree.getForeground();
            panel.setOpaque(true);
            // unselected signal row: the gradient bar - tree background on the left, the signal color (32%)
            // blended with the tree background (68%) on the right. Signals: the parse status in edit mode,
            // the diff mark in diff mode; a taken mark is grayed out and stays flat. The underlay is the
            // gradientUnderlay switch of the user preferences - someone bothered by it turns it off there.
            if (special != null
                    && !(treeDiffMarks != null && mark != null && mark.isTaken())
                    && WoodSettings.INSTANCE.getUserPreferences().isGradientUnderlay()) {
                gradientLeft = bg;
                gradientRight = blend(special, bg, 0.32f);
            }
        }

        panel.setBackground(bg);
        editLabel.setForeground(fg);
        infoLabel.setForeground(selected
                ? fg
                : UIManager.getColor("Label.disabledForeground"));
        // the compacted link target on a property row is the only link-colored text on the row
        if (rowLink != null && !selected) {
            final Color linkColor = WoodSettings.INSTANCE.getShownTheme().getColor(
                    WoodSettings.INSTANCE.getColorPrefix() + "fore.link");
            infoLabel.setForeground(linkColor != null ? linkColor : LINK_COLOR);
        }

        // tree diff view marks (concept docs/concepts/tree-diff-view.md sections 4 and 5): a tree without marks renders
        // exactly as before; the radiating badge is the only text change, the colors flow through the special
        // color above.
        if (mark != null && mark.isRadiating()) {
            editLabel.setText(editLabel.getText() + " \u21bb");
        }

        // tooltip with parse state, edit status and type info
        if (data != null) {
            panel.setToolTipText(buildTooltip(data, mark, stale));
        } else {
            panel.setToolTipText(null);
        }

        return panel;
    }

    /**
     * The display text of a link target: resolves the link tree-locally via the rendered tree's linking
     * set, then cross-file via {@link #CROSS_LINK_RESOLVER} (session bundle), and formats the target the
     * same way the target's own tree row renders it - with its type's {@code @editString} template when
     * declared, otherwise the {@code name} child property, otherwise the plain stub name. The wood object
     * id is deliberately NOT used as display text: a target without template/name shows as
     * {@code "Object"}, exactly like its row in the resource tree (an array target shows as
     * {@code "Array"}). Falls back to {@code "Object"} when the target cannot be resolved.
     *
     * @param tree the tree being rendered
     * @param link the link target (syn::id)
     * @return the display text of the link target, never null/blank
     */
    private static String targetDisplayText(JTree tree, String link) {
        EditNodeAbstract target = null;
        if (tree != null && tree.getModel() instanceof de.jare.tree.control.model.JackTreeModel jtm) {
            final de.jare.jsoncasted.editor.core.EditTree et = jtm.getEditTree();
            if (et != null && et.getLinkingSet() != null) {
                target = et.getLinkingSet().findLinkTarget(link);
            }
        }
        if (target == null && CROSS_LINK_RESOLVER != null) {
            try {
                target = CROSS_LINK_RESOLVER.apply(link);
            } catch (RuntimeException ignored) {
                target = null;
            }
        }
        if (target instanceof EditNodeProperty prop
                && prop.getType() == de.jare.jsoncasted.lang.JsonNodeType.ARRAY) {
            return "Array";
        }
        if (target instanceof EditNodeObject obj) {
            final String template = EditStringEvaluator.displayTemplateOf(obj);
            final String text;
            if (template != null && !template.isBlank()) {
                text = EditStringEvaluator.displayText(obj);
            } else {
                String nameValue = null;
                for (int i = 0; i < obj.getChildCount(); i++) {
                    if (obj.getChildAt(i) instanceof EditNodeProperty property
                            && "name".equals(property.getName()) && property.getValue() != null) {
                        nameValue = property.getValue();
                        break;
                    }
                }
                text = nameValue != null && !nameValue.isBlank() ? nameValue : obj.getName();
            }
            if (text != null && !text.isBlank()) {
                return text;
            }
            if (obj.getMintedDisplay() != null && !obj.getMintedDisplay().isBlank()) {
                return obj.getMintedDisplay();
            }
        }
        return "Object";
    }

    /**
     * The link target of a compacted link leaf: when a plain property node (not an array, not an arr node)
     * holds an object child that is a link reference, that child has no own swing row - the property row
     * renders it. A whole-array diamond link ({@code "field": <"syn::id">}) is covered by this plain rule:
     * its JSON value is the stub object, so the property type is OBJECT. Link items inside arrays
     * (children of an ARRAY property) are never compacted and return null here.
     *
     * @param data the row's edit node, may be null
     * @return the link target (syn::id), or null when the row carries no compacted link
     */
    private static String linkTargetOfPropertyRow(EditNode data) {
        if (data instanceof EditNodeProperty prop && !(data instanceof EditNodePropertyArr)
                && prop.getType() != de.jare.jsoncasted.lang.JsonNodeType.ARRAY) {
            for (int i = 0; i < prop.getChildCount(); i++) {
                if (prop.getChildAt(i) instanceof EditNodeObject obj && obj.isLinkReference()
                        && obj.getLinkTarget() != null && !obj.getLinkTarget().isEmpty()) {
                    return obj.getLinkTarget();
                }
            }
        }
        return null;
    }

    /**
     * Blends two colors: the first with the given weight, the second with the rest. Both stay opaque.
     *
     * @param first the dominant color, not null.
     * @param second the base color, not null.
     * @param weight the weight of the first color (0 to 1).
     * @return the blended color, never null.
     */
    private static Color blend(Color first, Color second, float weight) {
        final float[] f = first.getRGBColorComponents(null);
        final float[] s = second.getRGBColorComponents(null);
        return new Color(
                weight * f[0] + (1 - weight) * s[0],
                weight * f[1] + (1 - weight) * s[1],
                weight * f[2] + (1 - weight) * s[2]);
    }

    /**
     * Returns the accessibility prefix of a diff mark - the color independent twin of the mark color. The
     * stale mark shows its own prefix ([*] edited since the diff ran); a taken mark shows the checkmark only
     * (it is grayed out anyway).
     *
     * @param mark the diff mark, not null.
     * @param stale whether the marked node changed since the diff ran.
     * @return the prefix with trailing space, never null.
     */
    private static String prefixOf(DiffMark mark, boolean stale) {
        if (mark.isTaken()) {
            return "[\u2713] ";
        }
        final DiffMark.MarkType type = stale ? DiffMark.MarkType.EDITED : mark.getType();
        return switch (type) {
            case ADD -> "[+] ";
            case REMOVE -> "[-] ";
            case MODIFY -> "[~] ";
            case MOVE -> "[\u2192] ";
            case REORDER -> "[\u2195] ";
            case CONFLICT -> "[!!] ";
            case EDITED -> "[*] ";
        };
    }

    /**
     * Returns the diff marks map of the rendered tree's JackEditTree - the mode signal for the color rules: null
     * means edit mode (parse status colors show), a non-null map means diff mode (only diff colors show).
     *
     * @param tree the rendered tree.
     * @return the marks map, or null when this tree shows no diff view.
     */
    private Map<EditNodeAbstract, DiffMark> diffMarksOfTree(JTree tree) {
        if (tree == null) {
            return null;
        }
        final Object ancestor = SwingUtilities.getAncestorOfClass(JackEditTree.class, tree);
        return ancestor instanceof JackEditTree editor ? editor.getDiffMarks() : null;
    }

    private String buildTooltip(EditNode data, DiffMark mark, boolean stale) {
        StringBuilder sb = new StringBuilder("<html>");
        sb.append("<b>").append(escapeHtml(data.getName())).append("</b><br>");
        if (mark != null) {
            sb.append("Diff: ").append(mark.getType().name());
            if (mark.isRadiating()) {
                sb.append(" (radiating)");
            }
            if (!mark.getTooltip().isEmpty()) {
                sb.append("<br>").append(escapeHtml(mark.getTooltip()));
            }
            if (mark.isTaken()) {
                sb.append("<br>taken into this tree");
            } else if (stale) {
                sb.append("<br>changed since the diff ran - re-diff");
            }
            sb.append("<br>");
        }
        if (data instanceof EditNodeAbstract absNode) {
            sb.append("Parse: ").append(absNode.getParseState().getName()).append("<br>");
        }
        sb.append("Status: ").append(data.getEditStatus().getName());
        String msg = data.getEditMessage();
        if (msg != null && !msg.isEmpty()) {
            sb.append(" - ").append(escapeHtml(msg));
        }
        if (data instanceof EditNodeObject objNode) {
            JsonTypeDescriptor type = objNode.getJsonType();
            if (type != null) {
                sb.append("<br>Type: ").append(escapeHtml(type.getTypeName()));
            }
        } else if (data instanceof EditNodeProperty propNode) {
            JsonFieldDescriptor field = propNode.getJsonField();
            if (field != null) {
                sb.append("<br>Field: ").append(escapeHtml(field.getFieldName()));
            }
        }
        sb.append("</html>");
        return sb.toString();
    }

    private String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                   .replace("<", "&lt;")
                   .replace(">", "&gt;");
    }


    /**
     * F6 (dependent-models.md §11): does this node represent a described type entry whose {@code origin} field
     * is EXTERNAL or DEEP_EXTERNAL - i.e. an imported clone of another model's type?
     *
     * @param obj the node to check
     * @return true when the node has an origin child with an external value
     */
    static boolean hasExternalOrigin(EditNodeObject obj) {
        for (int i = 0; i < obj.getChildCount(); i++) {
            final EditNodeAbstract child = obj.getChildAt(i);
            if (JsonTerms.TERM_ORIGIN.equals(child.getName()) && child instanceof EditNodeProperty prop) {
                final String v = prop.getValue();
                return "EXTERNAL".equalsIgnoreCase(v) || "DEEP_EXTERNAL".equalsIgnoreCase(v);
            }
        }
        return false;
    }
}
