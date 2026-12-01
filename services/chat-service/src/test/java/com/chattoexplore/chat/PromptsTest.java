package com.chattoexplore.chat;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PromptsTest {

    static final Path REPO_PROMPTS = Path.of("prompts");

    @Test
    void loadsTheCommittedPromptFiles() {
        Prompts p = Prompts.load(REPO_PROMPTS);
        assertTrue(p.system().contains("search_figures") && p.system().contains("Final Answer"));
        assertEquals("Hiện tại bạn chưa có quyền thêm hoặc sửa thông tin danh nhân.", p.refusal());
        assertTrue(p.isWriteRequest("Thêm Nguyễn Văn A vào timeline"));
        assertTrue(p.isWriteRequest("Sửa năm sinh của Lê Lợi"));
        assertTrue(p.isWriteRequest("xoá Trần Hưng Đạo khỏi danh sách"));
        assertFalse(p.isWriteRequest("Trần Hưng Đạo là ai?"));
        assertFalse(p.isWriteRequest("Ai đã thêm chữ Quốc ngữ vào giáo dục?"));
        assertTrue(p.disputes("Thông tin về Lê Lợi bị sai"));
        assertFalse(p.disputes("Lê Lợi là ai?"));
        assertTrue(p.formatCorrection("thiếu X").startsWith("Câu trả lời trước không đúng định dạng (thiếu X)."));
        assertEquals("Thông tin này chưa có trong dữ liệu của ChatToExplore. Bạn có muốn bổ sung vào dòng thời gian không?", p.addOffer());
        for (String yes : new String[] {"Có", "có, bổ sung đi", "co", "OK", "ừ", "Đồng ý", "dong y", "muốn", "Vâng", "được"}) {
            assertTrue(p.isYes(yes), yes);
        }
        for (String no : new String[] {"Không", "không cần", "có lẽ không", "có thể cho tôi biết thêm không?", "Ông ấy mất năm nào?", "cô ấy là ai?"}) {
            assertFalse(p.isYes(no), no);
        }
    }

    @Test
    void ch17EditedPromptsAreUsedOnTheNextLoad(@TempDir Path dir) throws Exception {
        for (String f : Prompts.FILES) {
            Files.copy(REPO_PROMPTS.resolve(f), dir.resolve(f));
        }
        Files.writeString(dir.resolve("refusal.txt"), "Không được phép.\n");
        Files.writeString(dir.resolve("system.md"), "Hệ thống mới\n");
        Prompts p = Prompts.load(dir);
        assertEquals("Không được phép.", p.refusal());
        assertTrue(p.system().startsWith("Hệ thống mới"));
    }

    @Test
    void aMissingFileOrBadPatternStopsStartupWithTheFileName(@TempDir Path dir) throws Exception {
        for (String f : Prompts.FILES) {
            Files.copy(REPO_PROMPTS.resolve(f), dir.resolve(f));
        }
        Files.delete(dir.resolve("tools.md"));
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> Prompts.load(dir));
        assertTrue(e.getMessage().contains("tools.md"), e.getMessage());
        Files.copy(REPO_PROMPTS.resolve("tools.md"), dir.resolve("tools.md"));
        Files.writeString(dir.resolve("write-intent.txt"), "(unclosed\n");
        e = assertThrows(IllegalStateException.class, () -> Prompts.load(dir));
        assertTrue(e.getMessage().contains("write-intent.txt"), e.getMessage());
    }
}
