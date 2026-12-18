package com.m57.hermescontrol.ui.chat

/** Preserve the authoritative rows for history and reconnect. Search sees the same rows as the feed. */
internal fun phoneMessages(messages: List<ChatMessage>): List<ChatMessage> =
    messages.mapNotNull { message ->
        when {
            message.role == MessageRole.TOOL && message.toolOutputRiskData == null -> null
            message.role == MessageRole.ASSISTANT -> message.forPhone()
            else -> message
        }
    }

internal fun ChatMessage.forPhone(): ChatMessage = if (reasoningText.isEmpty()) this else copy(reasoningText = "")
