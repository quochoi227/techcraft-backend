package com.techcraft.techcraftbackend.service.impl;

import com.techcraft.techcraftbackend.dto.chat.ChatMessageDto;
import com.techcraft.techcraftbackend.dto.chat.SavedChatTurn;
import com.techcraft.techcraftbackend.dto.request.UpdateConversationTitleRequest;
import com.techcraft.techcraftbackend.dto.response.ChatConversationSummaryResponse;
import com.techcraft.techcraftbackend.dto.response.ChatMessageResponse;
import com.techcraft.techcraftbackend.dto.response.PageResponse;
import com.techcraft.techcraftbackend.dto.response.PcCaseResponse;
import com.techcraft.techcraftbackend.entity.ChatConversation;
import com.techcraft.techcraftbackend.entity.ChatMessage;
import com.techcraft.techcraftbackend.entity.User;
import com.techcraft.techcraftbackend.enums.ChatIntent;
import com.techcraft.techcraftbackend.enums.ChatMessageRole;
import com.techcraft.techcraftbackend.exception.ResourceNotFoundException;
import com.techcraft.techcraftbackend.repository.ChatConversationRepository;
import com.techcraft.techcraftbackend.repository.ChatMessageRepository;
import com.techcraft.techcraftbackend.repository.UserRepository;
import com.techcraft.techcraftbackend.service.ChatHistoryService;
import com.techcraft.techcraftbackend.service.PcConfigSuggestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ChatHistoryServiceImpl implements ChatHistoryService {

    private static final int MAX_TITLE_LENGTH = 80;
    private static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_CONVERSATION_TITLE = "Cuộc trò chuyện mới";

    private final ChatConversationRepository chatConversationRepository;
    private final ChatMessageRepository chatMessageRepository;
    private final UserRepository userRepository;
    private final PcConfigSuggestionService pcConfigSuggestionService;

    @Value("${app.chat.context-history-limit:20}")
    private int contextHistoryLimit;

    @Override
    @Transactional(readOnly = true)
    public List<ChatMessageDto> loadContextHistory(String userEmail, UUID conversationId) {
        User user = findUserByEmail(userEmail);
        ChatConversation conversation = findOwnedConversation(conversationId, user.getId());

        int limit = Math.max(contextHistoryLimit, 1);
        List<ChatMessage> recentMessages = new ArrayList<>(
                chatMessageRepository.findByConversationIdOrderByCreatedAtDesc(
                        conversation.getId(),
                        PageRequest.of(0, limit)
                )
        );
        Collections.reverse(recentMessages);

        return recentMessages.stream()
                .map(msg -> ChatMessageDto.builder()
                        .role(msg.getRole().toClientRole())
                        .content(msg.getContent())
                        .build())
                .toList();
    }

    @Override
    @Transactional
    public SavedChatTurn saveChatTurn(
            String userEmail,
            UUID conversationId,
            String userMessage,
            String assistantReply,
            ChatIntent detectedIntent,
            List<UUID> suggestedPcCaseIds,
            List<String> policySources
    ) {
        User user = findUserByEmail(userEmail);

        ChatConversation conversation;
        if (conversationId != null) {
            conversation = findOwnedConversation(conversationId, user.getId());
        } else {
            conversation = chatConversationRepository.save(ChatConversation.builder()
                    .user(user)
                    .title(generateTitle(userMessage))
                    .build());
        }

        ChatMessage userChatMessage = ChatMessage.builder()
                .conversation(conversation)
                .role(ChatMessageRole.USER)
                .content(userMessage)
                .build();
        chatMessageRepository.saveAndFlush(userChatMessage);

        ChatMessage assistantChatMessage = ChatMessage.builder()
                .conversation(conversation)
                .role(ChatMessageRole.ASSISTANT)
                .content(assistantReply)
                .detectedIntent(detectedIntent)
                .suggestedPcCaseIds(suggestedPcCaseIds != null ? new ArrayList<>(suggestedPcCaseIds) : new ArrayList<>())
                .policySources(policySources != null ? new ArrayList<>(policySources) : new ArrayList<>())
                .build();
        ChatMessage savedAssistantMessage = chatMessageRepository.save(assistantChatMessage);

        conversation.setUpdatedAt(Instant.now());
        chatConversationRepository.save(conversation);

        Instant timestamp = savedAssistantMessage.getCreatedAt() != null
                ? savedAssistantMessage.getCreatedAt()
                : Instant.now();

        return SavedChatTurn.builder()
                .conversationId(conversation.getId())
                .conversationTitle(conversation.getTitle())
                .assistantMessageId(savedAssistantMessage.getId())
                .timestamp(timestamp)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ChatConversationSummaryResponse> getUserConversations(String userEmail, int page, int size) {
        User user = findUserByEmail(userEmail);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        Page<ChatConversation> conversations = chatConversationRepository.findByUserIdOrderByUpdatedAtDesc(
                user.getId(),
                PageRequest.of(safePage, safeSize)
        );
        return PageResponse.from(conversations, this::toSummaryResponse);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<ChatMessageResponse> getConversationMessages(String userEmail, UUID conversationId, int page, int size) {
        User user = findUserByEmail(userEmail);
        ChatConversation conversation = findOwnedConversation(conversationId, user.getId());

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);

        Page<ChatMessage> messagePage = chatMessageRepository.findByConversationIdOrderByCreatedAtAsc(
                conversation.getId(),
                PageRequest.of(safePage, safeSize)
        );

        Set<UUID> allPcCaseIds = messagePage.getContent().stream()
                .map(ChatMessage::getSuggestedPcCaseIds)
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Map<UUID, PcCaseResponse> pcCaseMap = allPcCaseIds.isEmpty()
                ? Collections.emptyMap()
                : pcConfigSuggestionService.findFullPcCasesByIds(allPcCaseIds).stream()
                        .collect(Collectors.toMap(
                                PcCaseResponse::getId,
                                Function.identity(),
                                (existing, replacement) -> existing
                        ));

        return PageResponse.from(messagePage, msg -> toMessageResponse(msg, pcCaseMap));
    }

    @Override
    @Transactional
    public ChatConversationSummaryResponse updateConversationTitle(
            String userEmail,
            UUID conversationId,
            UpdateConversationTitleRequest request
    ) {
        User user = findUserByEmail(userEmail);
        ChatConversation conversation = findOwnedConversation(conversationId, user.getId());

        conversation.setTitle(request.getTitle().trim());
        conversation.setUpdatedAt(Instant.now());
        ChatConversation updated = chatConversationRepository.save(conversation);

        return toSummaryResponse(updated);
    }

    @Override
    @Transactional
    public void deleteConversation(String userEmail, UUID conversationId) {
        User user = findUserByEmail(userEmail);
        ChatConversation conversation = findOwnedConversation(conversationId, user.getId());
        chatConversationRepository.delete(conversation);
    }

    private User findUserByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy người dùng."));
    }

    private ChatConversation findOwnedConversation(UUID conversationId, UUID userId) {
        return chatConversationRepository.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy cuộc trò chuyện."));
    }

    private String generateTitle(String message) {
        if (message == null || message.isBlank()) {
            return DEFAULT_CONVERSATION_TITLE;
        }
        String normalized = message.replaceAll("\\s+", " ").trim();
        if (normalized.length() <= MAX_TITLE_LENGTH) {
            return normalized;
        }
        return normalized.substring(0, MAX_TITLE_LENGTH - 3).trim() + "...";
    }

    private ChatConversationSummaryResponse toSummaryResponse(ChatConversation conversation) {
        return ChatConversationSummaryResponse.builder()
                .id(conversation.getId())
                .title(conversation.getTitle())
                .createdAt(conversation.getCreatedAt())
                .updatedAt(conversation.getUpdatedAt())
                .build();
    }

    private ChatMessageResponse toMessageResponse(ChatMessage message, Map<UUID, PcCaseResponse> pcCaseMap) {
        List<PcCaseResponse> suggestedCases = message.getSuggestedPcCaseIds() == null
                ? Collections.emptyList()
                : message.getSuggestedPcCaseIds().stream()
                        .map(pcCaseMap::get)
                        .filter(Objects::nonNull)
                        .toList();

        List<String> sources = message.getPolicySources() != null
                ? new ArrayList<>(message.getPolicySources())
                : Collections.emptyList();

        return ChatMessageResponse.builder()
                .id(message.getId())
                .role(message.getRole().toClientRole())
                .content(message.getContent())
                .detectedIntent(message.getDetectedIntent())
                .suggestedPcCases(suggestedCases)
                .policySources(sources)
                .createdAt(message.getCreatedAt())
                .build();
    }
}
