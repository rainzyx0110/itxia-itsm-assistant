package com.itxia.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.itxia.attachment.ScreenshotAttachments;
import java.util.List;
import org.junit.jupiter.api.Test;

class ScreenshotContextTest {
    @Test
    void legacyOcrSummaryCannotReachFollowUpOrTicketHandoff() {
        var slot = new ConversationService.Slot();
        slot.symptomSummary = "Private name, private@example.com";
        slot.addAttachment(1L, List.of("PRIVATE_ACCOUNT_NAME", "0x80070005"));
        slot.sanitizeScreenshotContext();
        assertEquals("故障截图：0x80070005", slot.symptomSummary);
        assertEquals(List.of("0x80070005"), slot.ocrExtracts);
        slot.lastQuestion = "软件安装失败";
        slot.sanitizeScreenshotContext();
        assertEquals(slot.lastQuestion, slot.symptomSummary);
    }

    @Test
    void recognizesErrorCodesWithoutArbitraryIdentifiers() {
        var codes = ScreenshotAttachments.codes("PRIVATE_ACCOUNT_NAME 0X 80070005 ERR_NETWORK_CHANGED");
        assertEquals(List.of("0x80070005", "ERR_NETWORK_CHANGED"), codes);
        assertFalse(ScreenshotAttachments.codes("PAGE_FAULT_IN_NONPAGED_AREA").isEmpty());
    }
}
