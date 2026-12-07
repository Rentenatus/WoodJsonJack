import javax.swing.*;
import javax.swing.text.*;
import javax.swing.text.html.*;

public class HtmlProbe {
    public static void main(String[] args) throws Exception {
        JTextPane p = new JTextPane();
        p.setContentType("text/html");
        p.setText("<i>AI output appears here...</i>");
        appendHtml(p, "<span style=\"color:#7d7d7d\">→ SPLIT → loop \"sub\", 2 prompts</span><br>");
        appendHtml(p, "<span style=\"color:#7d7d7d\">→ SPLIT into 2 parts (loop \"sub\")</span><br>");
        appendHtml(p, "done: DONE<br>");
        SwingUtilities.invokeAndWait(() -> {});
        String t = p.getDocument().getText(0, p.getDocument().getLength());
        System.out.println("=== getText ===");
        System.out.println(t);
        System.out.println("=== count of SPLIT loop: " + t.split("SPLIT → loop", -1).length);
    }
    static void appendHtml(JTextPane outputPane, String html) {
        try {
            HTMLEditorKit kit = (HTMLEditorKit) outputPane.getEditorKit();
            HTMLDocument doc = (HTMLDocument) outputPane.getDocument();
            kit.insertHTML(doc, doc.getLength(), html, 0, 0, null);
            outputPane.setCaretPosition(doc.getLength());
        } catch (Exception e) { e.printStackTrace(); }
    }
}
