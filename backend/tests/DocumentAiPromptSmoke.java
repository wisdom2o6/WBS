import com.wisdom.wbs.dto.DocumentAiRequest;
import com.wisdom.wbs.service.DocumentAiPrompt;

/** Standalone regression checks: javac + java, no Spring/DB/provider needed. */
public class DocumentAiPromptSmoke {
    private static int checks = 0;

    private static void contains(DocumentAiRequest request, String expected) {
        if (!DocumentAiPrompt.validateAndBuild(request).contains(expected)) {
            throw new AssertionError("Unexpected instruction for " + request.action());
        }
        checks++;
    }

    private static void rejects(DocumentAiRequest request) {
        try {
            DocumentAiPrompt.validateAndBuild(request);
            throw new AssertionError("Invalid input accepted");
        } catch (IllegalArgumentException expected) {
            checks++;
        }
    }

    public static void main(String[] args) {
        contains(new DocumentAiRequest("write", "", "Write a brief", "", true), "Write");
        contains(new DocumentAiRequest("continue", "Text", "", "", true), "Continue");
        contains(new DocumentAiRequest("rewrite", "Text", "", "", true), "Rewrite");
        contains(new DocumentAiRequest("summarize", "Text", "", "", true), "Summarize");
        contains(new DocumentAiRequest("translate", "Text", "", "vi", true), "Vietnamese");
        rejects(new DocumentAiRequest("translate", "Text", "", "invalid", true));
        rejects(new DocumentAiRequest("rewrite", " ", "", "", true));
        rejects(new DocumentAiRequest("write", "", " ", "", true));
        rejects(new DocumentAiRequest("summarize", "x".repeat(12001), "", "", true));
        rejects(new DocumentAiRequest("write", "", "x".repeat(2001), "", true));
        rejects(new DocumentAiRequest("write", "", "Draft", "", false));
        rejects(new DocumentAiRequest("unsupported", "Text", "", "", true));
        rejects(null);
        System.out.println("Document AI prompt checks passed: " + checks);
    }
}
