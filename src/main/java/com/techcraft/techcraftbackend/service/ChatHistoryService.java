package com.techcraft.techcraftbackend.service;

import com.techcraft.techcraftbackend.dto.chat.ChatMessageDto;
import com.techcraft.techcraftbackend.dto.chat.SavedChatTurn;
import com.techcraft.techcraftbackend.dto.request.UpdateConversationTitleRequest;
import com.techcraft.techcraftbackend.dto.response.ChatConversationSummaryResponse;
import com.techcraft.techcraftbackend.dto.response.ChatMessageResponse;
import com.techcraft.techcraftbackend.dto.response.PageResponse;
import com.techcraft.techcraftbackend.enums.ChatIntent;

import java.util.List;
import java.util.UUID;

public interface ChatHistoryService {

    List<ChatMessageDto> loadContextHistory(String userEmail, UUID conversationId);

    SavedChatTurn saveChatTurn(
            String userEmail,
            UUID conversationId,
            String userMessage,
            String assistantReply,
            ChatIntent detectedIntent,
            List<UUID> suggestedPcCaseIds,
            List<String> policySources
    );

    PageResponse<ChatConversationSummaryResponse> getUserConversations(String userEmail, int page, int size);

    PageResponse<ChatMessageResponse> getConversationMessages(String userEmail, UUID conversationId, int page, int size);

    ChatConversationSummaryResponse updateConversationTitle(
            String userEmail,
            UUID conversationId,
            UpdateConversationTitleRequest request
    );

    void deleteConversation(String userEmail, UUID conversationId);
}
