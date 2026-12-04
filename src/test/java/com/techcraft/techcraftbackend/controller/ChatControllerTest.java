package com.techcraft.techcraftbackend.controller;

import com.techcraft.techcraftbackend.dto.request.ChatRequest;
import com.techcraft.techcraftbackend.dto.request.UpdateConversationTitleRequest;
import com.techcraft.techcraftbackend.dto.response.ChatConversationSummaryResponse;
import com.techcraft.techcraftbackend.dto.response.ChatMessageResponse;
import com.techcraft.techcraftbackend.dto.response.ChatResponse;
import com.techcraft.techcraftbackend.dto.response.PageResponse;
import com.techcraft.techcraftbackend.enums.ChatIntent;
import com.techcraft.techcraftbackend.service.ChatHistoryService;
import com.techcraft.techcraftbackend.service.ChatService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class ChatControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ChatService chatService;

    @MockitoBean
    private ChatHistoryService chatHistoryService;

    @Test
    void chat_PublicAccess_ReturnsOk() throws Exception {
        ChatRequest request = ChatRequest.builder()
                .message("Xin chào shop")
                .build();

        ChatResponse mockResponse = ChatResponse.builder()
                .reply("Chào bạn! TechCraft có thể hỗ trợ gì cho bạn?")
                .detectedIntent(ChatIntent.GENERAL_CHAT)
                .build();

        when(chatService.chat(any(ChatRequest.class), isNull())).thenReturn(mockResponse);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.reply").value("Chào bạn! TechCraft có thể hỗ trợ gì cho bạn?"))
                .andExpect(jsonPath("$.data.detectedIntent").value("GENERAL_CHAT"));
    }

    @Test
    @WithMockUser(username = "user@techcraft.com")
    void chat_AuthenticatedUser_ReturnsConversationMetadata() throws Exception {
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();
        ChatRequest request = ChatRequest.builder()
                .message("Tư vấn PC gaming")
                .build();

        ChatResponse mockResponse = ChatResponse.builder()
                .conversationId(convId)
                .conversationTitle("Tư vấn PC gaming")
                .messageId(msgId)
                .reply("Gợi ý cấu hình PC gaming...")
                .detectedIntent(ChatIntent.PC_RECOMMENDATION)
                .build();

        when(chatService.chat(any(ChatRequest.class), eq("user@techcraft.com"))).thenReturn(mockResponse);

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.conversationId").value(convId.toString()))
                .andExpect(jsonPath("$.data.conversationTitle").value("Tư vấn PC gaming"))
                .andExpect(jsonPath("$.data.messageId").value(msgId.toString()));
    }

    @Test
    void chat_BlankMessage_ReturnsBadRequest() throws Exception {
        ChatRequest request = ChatRequest.builder()
                .message("")
                .build();

        mockMvc.perform(post("/api/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void getConversations_Unauthenticated_ReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/chat/conversations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    @WithMockUser(username = "user@techcraft.com")
    void getConversations_Authenticated_ReturnsPagedList() throws Exception {
        UUID convId = UUID.randomUUID();
        ChatConversationSummaryResponse summary = ChatConversationSummaryResponse.builder()
                .id(convId)
                .title("Tư vấn PC 20 triệu")
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build();

        PageResponse<ChatConversationSummaryResponse> page = PageResponse.<ChatConversationSummaryResponse>builder()
                .content(List.of(summary))
                .page(0)
                .size(20)
                .totalElements(1)
                .totalPages(1)
                .first(true)
                .last(true)
                .empty(false)
                .build();

        when(chatHistoryService.getUserConversations("user@techcraft.com", 0, 20)).thenReturn(page);

        mockMvc.perform(get("/api/chat/conversations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content[0].id").value(convId.toString()))
                .andExpect(jsonPath("$.data.content[0].title").value("Tư vấn PC 20 triệu"));
    }

    @Test
    @WithMockUser(username = "user@techcraft.com")
    void getConversationMessages_Authenticated_ReturnsPagedMessages() throws Exception {
        UUID convId = UUID.randomUUID();
        UUID msgId = UUID.randomUUID();
        ChatMessageResponse msg = ChatMessageResponse.builder()
                .id(msgId)
                .role("assistant")
                .content("Chào bạn!")
                .detectedIntent(ChatIntent.GENERAL_CHAT)
                .createdAt(Instant.now())
                .build();

        PageResponse<ChatMessageResponse> page = PageResponse.<ChatMessageResponse>builder()
                .content(List.of(msg))
                .page(0)
                .size(50)
                .totalElements(1)
                .totalPages(1)
                .first(true)
                .last(true)
                .empty(false)
                .build();

        when(chatHistoryService.getConversationMessages("user@techcraft.com", convId, 0, 50)).thenReturn(page);

        mockMvc.perform(get("/api/chat/conversations/{id}/messages", convId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.content[0].id").value(msgId.toString()))
                .andExpect(jsonPath("$.data.content[0].role").value("assistant"));
    }

    @Test
    @WithMockUser(username = "user@techcraft.com")
    void updateConversationTitle_Authenticated_ReturnsUpdatedSummary() throws Exception {
        UUID convId = UUID.randomUUID();
        UpdateConversationTitleRequest request = UpdateConversationTitleRequest.builder()
                .title("PC Gaming 2026")
                .build();

        ChatConversationSummaryResponse updated = ChatConversationSummaryResponse.builder()
                .id(convId)
                .title("PC Gaming 2026")
                .build();

        when(chatHistoryService.updateConversationTitle(eq("user@techcraft.com"), eq(convId), any(UpdateConversationTitleRequest.class)))
                .thenReturn(updated);

        mockMvc.perform(patch("/api/chat/conversations/{id}", convId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.title").value("PC Gaming 2026"));
    }

    @Test
    @WithMockUser(username = "user@techcraft.com")
    void updateConversationTitle_BlankTitle_ReturnsBadRequest() throws Exception {
        UUID convId = UUID.randomUUID();
        UpdateConversationTitleRequest request = UpdateConversationTitleRequest.builder()
                .title("   ")
                .build();

        mockMvc.perform(patch("/api/chat/conversations/{id}", convId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    @WithMockUser(username = "user@techcraft.com")
    void deleteConversation_Authenticated_ReturnsOk() throws Exception {
        UUID convId = UUID.randomUUID();

        mockMvc.perform(delete("/api/chat/conversations/{id}", convId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        verify(chatHistoryService).deleteConversation("user@techcraft.com", convId);
    }
}
