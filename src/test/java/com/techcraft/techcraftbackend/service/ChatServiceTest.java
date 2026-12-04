package com.techcraft.techcraftbackend.service;

import com.techcraft.techcraftbackend.dto.chat.ChatMessageDto;
import com.techcraft.techcraftbackend.dto.chat.SavedChatTurn;
import com.techcraft.techcraftbackend.dto.request.ChatRequest;
import com.techcraft.techcraftbackend.dto.response.ChatResponse;
import com.techcraft.techcraftbackend.dto.response.PcCaseResponse;
import com.techcraft.techcraftbackend.enums.ChatIntent;
import com.techcraft.techcraftbackend.exception.UnauthorizedException;
import com.techcraft.techcraftbackend.repository.projection.ChunkSimilarityProjection;
import com.techcraft.techcraftbackend.service.impl.ChatServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ChatServiceTest {

    @Mock
    private IntentClassifierService intentClassifierService;

    @Mock
    private RagService ragService;

    @Mock
    private PcConfigSuggestionService pcConfigSuggestionService;

    @Mock
    private GeminiService geminiService;

    @Mock
    private ChatHistoryService chatHistoryService;

    @InjectMocks
    private ChatServiceImpl chatService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(chatService, "topK", 4);
        ReflectionTestUtils.setField(chatService, "minSimilarity", 0.55);
    }

    @Test
    void chat_GeneralChat_Guest_DoesNotQueryRagNorPcConfigNorHistory() {
        ChatRequest request = ChatRequest.builder().message("Xin chào shop").build();
        when(intentClassifierService.classify("Xin chào shop")).thenReturn(ChatIntent.GENERAL_CHAT);
        when(geminiService.generateText(anyString(), anyList(), eq("Xin chào shop")))
                .thenReturn("Chào bạn! Tôi có thể giúp gì cho bạn?");

        ChatResponse response = chatService.chat(request, null);

        assertNotNull(response);
        assertNull(response.getConversationId());
        assertNull(response.getMessageId());
        assertEquals("Chào bạn! Tôi có thể giúp gì cho bạn?", response.getReply());
        assertEquals(ChatIntent.GENERAL_CHAT, response.getDetectedIntent());

        verifyNoInteractions(ragService, chatHistoryService);
        verify(pcConfigSuggestionService, never()).getAvailablePcCasesPromptText();
    }

    @Test
    void chat_GuestWithConversationId_ThrowsUnauthorized() {
        ChatRequest request = ChatRequest.builder()
                .message("Tiếp tục cuộc trò chuyện")
                .conversationId(UUID.randomUUID())
                .build();

        assertThrows(UnauthorizedException.class, () -> chatService.chat(request, null));
        verifyNoInteractions(intentClassifierService, ragService, pcConfigSuggestionService, geminiService, chatHistoryService);
    }

    @Test
    void chat_PolicyInquiry_Guest_QueriesOnlyRag() {
        ChatRequest request = ChatRequest.builder().message("Chính sách bảo hành").build();
        when(intentClassifierService.classify("Chính sách bảo hành")).thenReturn(ChatIntent.POLICY_INQUIRY);

        ChunkSimilarityProjection chunk = mock(ChunkSimilarityProjection.class);
        when(chunk.getDocumentTitle()).thenReturn("Chính sách bảo hành TechCraft");
        when(chunk.getContent()).thenReturn("Bảo hành 36 tháng");

        when(ragService.searchSimilarChunks(eq("Chính sách bảo hành"), anyInt(), anyDouble()))
                .thenReturn(List.of(chunk));

        when(geminiService.generateText(anyString(), anyList(), eq("Chính sách bảo hành")))
                .thenReturn("Thời gian bảo hành là 36 tháng.");

        ChatResponse response = chatService.chat(request, null);

        assertNotNull(response);
        assertEquals(ChatIntent.POLICY_INQUIRY, response.getDetectedIntent());
        assertEquals(1, response.getPolicySources().size());
        assertEquals("Chính sách bảo hành TechCraft", response.getPolicySources().get(0));

        verify(ragService, times(1)).searchSimilarChunks(eq("Chính sách bảo hành"), anyInt(), anyDouble());
        verify(pcConfigSuggestionService, never()).getAvailablePcCasesPromptText();
        verifyNoInteractions(chatHistoryService);
    }

    @Test
    void chat_PcRecommendation_Guest_QueriesOnlyPcConfigAndExtractsCards() {
        ChatRequest request = ChatRequest.builder().message("Tư vấn build PC 20 triệu").build();
        when(intentClassifierService.classify("Tư vấn build PC 20 triệu")).thenReturn(ChatIntent.PC_RECOMMENDATION);

        UUID caseId = UUID.randomUUID();
        when(pcConfigSuggestionService.getAvailablePcCasesPromptText())
                .thenReturn("Danh sách PC Case khả dụng: Gaming 20M");

        when(geminiService.generateText(anyString(), anyList(), eq("Tư vấn build PC 20 triệu")))
                .thenReturn("Cấu hình phù hợp là [PC_CASE_ID: " + caseId + "] Gaming 20M.");

        when(pcConfigSuggestionService.extractPcCaseIds(anyString())).thenReturn(Set.of(caseId));
        PcCaseResponse caseResponse = PcCaseResponse.builder().id(caseId).name("Gaming 20M").build();
        when(pcConfigSuggestionService.findFullPcCasesByIds(Set.of(caseId))).thenReturn(List.of(caseResponse));

        ChatResponse response = chatService.chat(request, null);

        assertNotNull(response);
        assertEquals(ChatIntent.PC_RECOMMENDATION, response.getDetectedIntent());
        assertEquals(1, response.getSuggestedPcCases().size());
        assertEquals("Gaming 20M", response.getSuggestedPcCases().get(0).getName());

        verify(pcConfigSuggestionService, times(1)).getAvailablePcCasesPromptText();
        verifyNoInteractions(ragService, chatHistoryService);
    }

    @Test
    void chat_AuthenticatedUser_NewConversation_SavesHistoryAndReturnsMetadata() {
        String email = "user@techcraft.com";
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();
        Instant now = Instant.now();

        ChatRequest request = ChatRequest.builder().message("Xin chào shop").build();
        when(intentClassifierService.classify("Xin chào shop")).thenReturn(ChatIntent.GENERAL_CHAT);
        when(geminiService.generateText(anyString(), eq(Collections.emptyList()), eq("Xin chào shop")))
                .thenReturn("Chào bạn! Tôi có thể giúp gì?");
        when(pcConfigSuggestionService.extractPcCaseIds(anyString())).thenReturn(Collections.emptySet());
        when(pcConfigSuggestionService.findFullPcCasesByIds(Collections.emptySet())).thenReturn(Collections.emptyList());
        when(chatHistoryService.saveChatTurn(
                eq(email),
                isNull(),
                eq("Xin chào shop"),
                eq("Chào bạn! Tôi có thể giúp gì?"),
                eq(ChatIntent.GENERAL_CHAT),
                eq(Collections.emptyList()),
                eq(Collections.emptyList())
        )).thenReturn(SavedChatTurn.builder()
                .conversationId(convId)
                .conversationTitle("Xin chào shop")
                .assistantMessageId(msgId)
                .timestamp(now)
                .build());

        ChatResponse response = chatService.chat(request, email);

        assertNotNull(response);
        assertEquals(convId, response.getConversationId());
        assertEquals("Xin chào shop", response.getConversationTitle());
        assertEquals(msgId, response.getMessageId());
        assertEquals(now, response.getTimestamp());

        verify(chatHistoryService, never()).loadContextHistory(anyString(), any());
        verify(chatHistoryService, times(1)).saveChatTurn(
                eq(email), isNull(), eq("Xin chào shop"), eq("Chào bạn! Tôi có thể giúp gì?"),
                eq(ChatIntent.GENERAL_CHAT), eq(Collections.emptyList()), eq(Collections.emptyList())
        );
    }

    @Test
    void chat_AuthenticatedUser_ExistingConversation_LoadsContextFromDb() {
        String email = "user@techcraft.com";
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();

        List<ChatMessageDto> dbHistory = List.of(
                ChatMessageDto.builder().role("user").content("Mình cần build PC").build(),
                ChatMessageDto.builder().role("assistant").content("Ngân sách bạn bao nhiêu?").build()
        );

        ChatRequest request = ChatRequest.builder()
                .message("Khoảng 20 triệu")
                .conversationId(convId)
                .build();

        when(chatHistoryService.loadContextHistory(email, convId)).thenReturn(dbHistory);
        when(intentClassifierService.classify("Khoảng 20 triệu")).thenReturn(ChatIntent.GENERAL_CHAT);
        when(geminiService.generateText(anyString(), eq(dbHistory), eq("Khoảng 20 triệu")))
                .thenReturn("Với 20 triệu bạn có thể chọn cấu hình tầm trung.");
        when(pcConfigSuggestionService.extractPcCaseIds(anyString())).thenReturn(Collections.emptySet());
        when(pcConfigSuggestionService.findFullPcCasesByIds(Collections.emptySet())).thenReturn(Collections.emptyList());
        when(chatHistoryService.saveChatTurn(
                eq(email), eq(convId), eq("Khoảng 20 triệu"),
                eq("Với 20 triệu bạn có thể chọn cấu hình tầm trung."),
                eq(ChatIntent.GENERAL_CHAT), eq(Collections.emptyList()), eq(Collections.emptyList())
        )).thenReturn(SavedChatTurn.builder()
                .conversationId(convId)
                .conversationTitle("Mình cần build PC")
                .assistantMessageId(msgId)
                .timestamp(Instant.now())
                .build());

        ChatResponse response = chatService.chat(request, email);

        assertEquals(convId, response.getConversationId());
        assertEquals(msgId, response.getMessageId());
        verify(chatHistoryService, times(1)).loadContextHistory(email, convId);
        verify(geminiService, times(1)).generateText(anyString(), eq(dbHistory), eq("Khoảng 20 triệu"));
    }
}
