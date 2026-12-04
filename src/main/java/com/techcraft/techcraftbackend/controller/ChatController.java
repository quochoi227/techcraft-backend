package com.techcraft.techcraftbackend.controller;

import com.techcraft.techcraftbackend.dto.ApiResponse;
import com.techcraft.techcraftbackend.dto.request.ChatRequest;
import com.techcraft.techcraftbackend.dto.request.UpdateConversationTitleRequest;
import com.techcraft.techcraftbackend.dto.response.ChatConversationSummaryResponse;
import com.techcraft.techcraftbackend.dto.response.ChatMessageResponse;
import com.techcraft.techcraftbackend.dto.response.ChatResponse;
import com.techcraft.techcraftbackend.dto.response.PageResponse;
import com.techcraft.techcraftbackend.exception.UnauthorizedException;
import com.techcraft.techcraftbackend.service.ChatHistoryService;
import com.techcraft.techcraftbackend.service.ChatService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final ChatHistoryService chatHistoryService;

    @PostMapping("/chat")
    public ResponseEntity<ApiResponse<ChatResponse>> chat(
            Principal principal,
            @Valid @RequestBody ChatRequest request) {
        String userEmail = principal != null ? principal.getName() : null;
        ChatResponse response = chatService.chat(request, userEmail);
        return ResponseEntity.ok(ApiResponse.success("Phản hồi từ AI Chatbot thành công!", response));
    }

    @GetMapping("/chat/conversations")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<PageResponse<ChatConversationSummaryResponse>>> getConversations(
            Principal principal,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        String userEmail = requireAuthenticatedEmail(principal);
        PageResponse<ChatConversationSummaryResponse> response = chatHistoryService.getUserConversations(userEmail, page, size);
        return ResponseEntity.ok(ApiResponse.success("Lấy danh sách cuộc trò chuyện thành công!", response));
    }

    @GetMapping("/chat/conversations/{id}/messages")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<PageResponse<ChatMessageResponse>>> getConversationMessages(
            Principal principal,
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        String userEmail = requireAuthenticatedEmail(principal);
        PageResponse<ChatMessageResponse> response = chatHistoryService.getConversationMessages(userEmail, id, page, size);
        return ResponseEntity.ok(ApiResponse.success("Lấy lịch sử tin nhắn thành công!", response));
    }

    @PatchMapping("/chat/conversations/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ChatConversationSummaryResponse>> updateConversationTitle(
            Principal principal,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateConversationTitleRequest request) {
        String userEmail = requireAuthenticatedEmail(principal);
        ChatConversationSummaryResponse response = chatHistoryService.updateConversationTitle(userEmail, id, request);
        return ResponseEntity.ok(ApiResponse.success("Cập nhật tiêu đề cuộc trò chuyện thành công!", response));
    }

    @DeleteMapping("/chat/conversations/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> deleteConversation(
            Principal principal,
            @PathVariable UUID id) {
        String userEmail = requireAuthenticatedEmail(principal);
        chatHistoryService.deleteConversation(userEmail, id);
        return ResponseEntity.ok(ApiResponse.success("Xoá cuộc trò chuyện thành công!", null));
    }

    private String requireAuthenticatedEmail(Principal principal) {
        if (principal == null || principal.getName() == null) {
            throw new UnauthorizedException("Vui lòng đăng nhập để thực hiện chức năng này.");
        }
        return principal.getName();
    }
}
