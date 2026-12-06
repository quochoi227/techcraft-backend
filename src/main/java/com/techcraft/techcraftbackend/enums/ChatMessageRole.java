package com.techcraft.techcraftbackend.enums;

public enum ChatMessageRole {
    USER,
    ASSISTANT;

    public String toClientRole() {
        return this == ASSISTANT ? "assistant" : "user";
    }
}
