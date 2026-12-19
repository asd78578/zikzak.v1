package com.example.zikzak.messageservice.message.dto;

import java.util.List;

public record MessageCursorPage(
        List<MessageResponse> content,
        boolean hasMore,
        Long nextBeforeId
) {
}
