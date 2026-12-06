package com.techcraft.techcraftbackend.entity;

import com.techcraft.techcraftbackend.enums.ChatIntent;
import com.techcraft.techcraftbackend.enums.ChatMessageRole;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(
        name = "chat_messages",
        indexes = {
                @Index(name = "idx_chat_messages_conv_created", columnList = "conversation_id, created_at ASC")
        }
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChatMessage {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "conversation_id", nullable = false)
    private ChatConversation conversation;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 20)
    private ChatMessageRole role;

    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    private String content;

    @Enumerated(EnumType.STRING)
    @Column(name = "detected_intent", length = 30)
    private ChatIntent detectedIntent;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "suggested_pc_case_ids", columnDefinition = "jsonb")
    @Builder.Default
    private List<UUID> suggestedPcCaseIds = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "policy_sources", columnDefinition = "jsonb")
    @Builder.Default
    private List<String> policySources = new ArrayList<>();

    @CreationTimestamp
    @Column(name = "created_at", updatable = false)
    private Instant createdAt;
}
