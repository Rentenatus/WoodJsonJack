package de.jare.tree.ui;

import de.jare.debug.JsonDebugLevel;
import de.jare.jsoncasted.lang.JsonBundle;
import de.jare.jsoncasted.lang.JsonNode;
import de.jare.jsoncasted.lang.JsonNodeType;
import de.jare.jsoncasted.lang.JsonResource;
import java.io.File;
import java.util.Map;
import org.testng.annotations.Test;

public class ScratchParseTreeNGTest {

    @Test
    public void dumpParseTree() throws Exception {
        final File main = new File("sandbox/project001/json/otherBundle/test_write_5args.json");
        final JsonBundle bundle = JsonBundle.open(main, JsonDebugLevel.SIMPLE);
        try {
            final JsonResource mainRes = bundle.getMainResource();
            System.out.println("SCRATCH main resource file=" + mainRes.getResourceFile()
                    + " providerName=" + mainRes.getProviderName());
            System.out.println("SCRATCH synonyms=" + bundle.getSortedSynonyms());
            dump(mainRes.getRoot(), 0);
            for (String syn : bundle.getSortedSynonyms()) {
                final JsonResource sub = bundle.findBySynonym(syn);
                System.out.println("SCRATCH --- sub " + syn + " file=" + (sub != null ? sub.getResourceFile() : "null"));
                if (sub != null) {
                    dump(sub.getRoot(), 1);
                }
            }
        } finally {
            bundle.close();
        }
    }

    private static void dump(JsonNode node, int depth) {
        if (node == null) {
            return;
        }
        final StringBuilder sb = new StringBuilder();
        sb.append("  ".repeat(depth));
        sb.append("type=").append(node.getType());
        final Map<String, JsonNode> members = node.asObjectValues();
        if (members != null) {
            for (Map.Entry<String, JsonNode> e : members.entrySet()) {
                if ("_woodLink".equals(e.getKey())) {
                    sb.append(" _woodLink=").append(e.getValue().asText());
                }
                if ("_woodObjectId".equals(e.getKey())) {
                    sb.append(" _woodObjectId=").append(e.getValue().asText());
                }
            }
            int shown = 0;
            for (Map.Entry<String, JsonNode> e : members.entrySet()) {
                if (e.getKey().startsWith("_wood")) {
                    continue;
                }
                sb.append(shown == 0 ? " keys=" : ",").append(e.getKey());
                shown++;
            }
        } else if (node.asArray() != null) {
            sb.append(" len=").append(node.asArray().size());
        } else {
            sb.append(" text=").append(node.asText());
        }
        System.out.println("SCRATCH" + sb);
        if (members != null) {
            for (Map.Entry<String, JsonNode> e : members.entrySet()) {
                if (!e.getKey().startsWith("_wood")) {
                    System.out.println("SCRATCH" + "  ".repeat(depth) + "." + e.getKey());
                    dump(e.getValue(), depth + 2);
                }
            }
        }
        if (node.asArray() != null) {
            int i = 0;
            for (JsonNode child : node.asArray()) {
                System.out.println("SCRATCH" + "  ".repeat(depth) + "[" + i++ + "]");
                dump(child, depth + 2);
            }
        }
    }
}
