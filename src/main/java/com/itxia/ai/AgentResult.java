package com.itxia.ai;

import com.itxia.kb.WikiSearch;
import java.util.List;

public record AgentResult(String mode, String answer, List<WikiSearch.Article> sources,
                          List<ActionService.ActionCard> actionCards, List<ToolTrace> traces,
                          boolean troubleshoot) {
}
