package com.techcraft.techcraftbackend.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateConversationTitleRequest {

    @NotBlank(message = "Tiêu đề cuộc trò chuyện không được để trống")
    @Size(max = 255, message = "Tiêu đề cuộc trò chuyện tối đa 255 ký tự")
    private String title;
}
