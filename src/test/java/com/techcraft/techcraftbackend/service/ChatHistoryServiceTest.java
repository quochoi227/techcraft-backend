package com.techcraft.techcraftbackend.service;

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
import com.techcraft.techcraftbackend.service.impl.ChatHistoryServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatHistoryServiceTest {

    @Mock
    private ChatConversationRepository chatConversationRepository;

    @Mock
    private ChatMessageRepository chatMessageRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private PcConfigSuggestionService pcConfigSuggestionService;

    @InjectMocks
    private ChatHistoryServiceImpl chatHistoryService;

    private User testUser;
    private UUID userId;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(chatHistoryService, "contextHistoryLimit", 20);
        userId = UUID.randomUUID();
        testUser = User.builder()
                .id(userId)
                .email("user@techcraft.com")
                .build();
    }

    @Test
    void loadContextHistory_ReversesDescendingMessagesIntoChronologicalOrder() {
        UUID convId = UUID.randomUUID();
        ChatConversation conversation = ChatConversation.builder().id(convId).user(testUser).title("Test").build();

        ChatMessage newerMsg = ChatMessage.builder()
                .id(UUID.randomUUID())
                .role(ChatMessageRole.ASSISTANT)
                .content("Chào bạn!")
                .build();
        ChatMessage olderMsg = ChatMessage.builder()
                .id(UUID.randomUUID())
                .role(ChatMessageRole.USER)
                .content("Xin chào")
                .build();

        when(userRepository.findByEmail(testUser.getEmail())).thenReturn(Optional.of(testUser));
        when(chatConversationRepository.findByIdAndUserId(convId, userId)).thenReturn(Optional.of(conversation));
        when(chatMessageRepository.findByConversationIdOrderByCreatedAtDesc(eq(convId), any(Pageable.class)))
                .thenReturn(List.of(newerMsg, olderMsg));

        List<ChatMessageDto> history = chatHistoryService.loadContextHistory(testUser.getEmail(), convId);

        assertEquals(2, history.size());
        assertEquals("user", history.get(0).getRole());
        assertEquals("Xin chào", history.get(0).getContent());
        assertEquals("assistant", history.get(1).getRole());
        assertEquals("Chào bạn!", history.get(1).getContent());
    }

    @Test
    void loadContextHistory_ConversationNotOwned_ThrowsResourceNotFound() {
        UUID convId = UUID.randomUUID();
        when(userRepository.findByEmail(testUser.getEmail())).thenReturn(Optional.of(testUser));
        when(chatConversationRepository.findByIdAndUserId(convId, userId)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> chatHistoryService.loadContextHistory(testUser.getEmail(), convId));
    }

    @Test
    void saveChatTurn_NewConversation_CreatesWithTruncatedTitleAndSavesTwoMessages() {
        UUID newConvId = UUID.randomUUID();
        UUID assistantMsgId = UUID.randomUUID();
        String longMessage = "Mình muốn tư vấn build một bộ máy tính chơi game AAA và làm đồ họa 3D nặng trong tầm giá khoảng 35 triệu đồng";

        when(userRepository.findByEmail(testUser.getEmail())).thenReturn(Optional.of(testUser));
        when(chatConversationRepository.save(any(ChatConversation.class))).thenAnswer(invocation -> {
            ChatConversation conv = invocation.getArgument(0);
            if (conv.getId() == null) {
                conv.setId(newConvId);
            }
            return conv;
        });
        when(chatMessageRepository.saveAndFlush(any(ChatMessage.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(chatMessageRepository.save(any(ChatMessage.class))).thenAnswer(invocation -> {
            ChatMessage msg = invocation.getArgument(0);
            msg.setId(assistantMsgId);
            msg.setCreatedAt(Instant.now());
            return msg;
        });

        SavedChatTurn result = chatHistoryService.saveChatTurn(
                testUser.getEmail(),
                null,
                longMessage,
                "Dưới đây là cấu hình gợi ý...",
                ChatIntent.PC_RECOMMENDATION,
                List.of(UUID.randomUUID()),
                List.of()
        );

        assertEquals(newConvId, result.getConversationId());
        assertEquals(assistantMsgId, result.getAssistantMessageId());
        assertTrue(result.getConversationTitle().length() <= 80);
        assertTrue(result.getConversationTitle().endsWith("..."));

        verify(chatMessageRepository, times(1)).saveAndFlush(any(ChatMessage.class));
        verify(chatMessageRepository, times(1)).save(any(ChatMessage.class));
    }

    @Test
    void getConversationMessages_BatchHydratesSuggestedPcCasesInSingleQuery() {
        UUID convId = UUID.randomUUID();
        UUID caseId1 = UUID.randomUUID();
        UUID caseId2 = UUID.randomUUID();
        ChatConversation conversation = ChatConversation.builder().id(convId).user(testUser).title("Test").build();

        ChatMessage userMsg = ChatMessage.builder()
                .id(UUID.randomUUID())
                .role(ChatMessageRole.USER)
                .content("Tư vấn PC")
                .createdAt(Instant.now())
                .build();
        ChatMessage assistantMsg = ChatMessage.builder()
                .id(UUID.randomUUID())
                .role(ChatMessageRole.ASSISTANT)
                .content("Gợi ý 2 cấu hình")
                .detectedIntent(ChatIntent.PC_RECOMMENDATION)
                .suggestedPcCaseIds(List.of(caseId1, caseId2))
                .policySources(List.of("Chính sách bảo hành"))
                .createdAt(Instant.now())
                .build();

        Page<ChatMessage> msgPage = new PageImpl<>(List.of(userMsg, assistantMsg));
        when(userRepository.findByEmail(testUser.getEmail())).thenReturn(Optional.of(testUser));
        when(chatConversationRepository.findByIdAndUserId(convId, userId)).thenReturn(Optional.of(conversation));
        when(chatMessageRepository.findByConversationIdOrderByCreatedAtAsc(eq(convId), any(Pageable.class)))
                .thenReturn(msgPage);

        PcCaseResponse case1 = PcCaseResponse.builder().id(caseId1).name("Case 1").build();
        PcCaseResponse case2 = PcCaseResponse.builder().id(caseId2).name("Case 2").build();
        when(pcConfigSuggestionService.findFullPcCasesByIds(Set.of(caseId1, caseId2)))
                .thenReturn(List.of(case1, case2));

        PageResponse<ChatMessageResponse> response = chatHistoryService.getConversationMessages(testUser.getEmail(), convId, 0, 50);

        assertEquals(2, response.getContent().size());
        assertTrue(response.getContent().get(0).getSuggestedPcCases().isEmpty());
        assertEquals(2, response.getContent().get(1).getSuggestedPcCases().size());
        assertEquals("Case 1", response.getContent().get(1).getSuggestedPcCases().get(0).getName());
        assertEquals(List.of("Chính sách bảo hành"), response.getContent().get(1).getPolicySources());

        verify(pcConfigSuggestionService, times(1)).findFullPcCasesByIds(anySet());
    }

    @Test
    void updateConversationTitle_UpdatesAndReturnsSummary() {
        UUID convId = UUID.randomUUID();
        ChatConversation conversation = ChatConversation.builder()
                .id(convId)
                .user(testUser)
                .title("Old Title")
                .build();

        when(userRepository.findByEmail(testUser.getEmail())).thenReturn(Optional.of(testUser));
        when(chatConversationRepository.findByIdAndUserId(convId, userId)).thenReturn(Optional.of(conversation));
        when(chatConversationRepository.save(any(ChatConversation.class))).thenAnswer(invocation -> invocation.getArgument(0));

        ChatConversationSummaryResponse updated = chatHistoryService.updateConversationTitle(
                testUser.getEmail(),
                convId,
                UpdateConversationTitleRequest.builder().title("  New Title  ").build()
        );

        assertEquals("New Title", updated.getTitle());
        ArgumentCaptor<ChatConversation> captor = ArgumentCaptor.forClass(ChatConversation.class);
        verify(chatConversationRepository).save(captor.capture());
        assertEquals("New Title", captor.getValue().getTitle());
    }

    @Test
    void deleteConversation_OwnedConversation_DeletesSuccessfully() {
        UUID convId = UUID.randomUUID();
        ChatConversation conversation = ChatConversation.builder().id(convId).user(testUser).title("To Delete").build();

        when(userRepository.findByEmail(testUser.getEmail())).thenReturn(Optional.of(testUser));
        when(chatConversationRepository.findByIdAndUserId(convId, userId)).thenReturn(Optional.of(conversation));

        chatHistoryService.deleteConversation(testUser.getEmail(), convId);

        verify(chatConversationRepository, times(1)).delete(conversation);
    }
}
