package com.competitionpartner.modules.assistant;

import java.util.List;
import java.util.Map;

public interface AssistantModelClient {
    record Reply(String text,Long inputTokens,Long outputTokens) {}
    Reply complete(List<Map<String,String>> messages);
}
