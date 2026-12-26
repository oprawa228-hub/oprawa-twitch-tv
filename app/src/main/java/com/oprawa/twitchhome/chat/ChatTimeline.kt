package com.oprawa.twitchhome.chat

internal object ChatTimeline {
    private const val LIMIT = 150

    fun apply(messages: List<ChatMessage>, event: IrcEvent?): List<ChatMessage> =
        if (event == null) messages else applyFrame(messages, listOf(event))

    fun applyFrame(messages: List<ChatMessage>, events: List<IrcEvent>): List<ChatMessage> {
        if (events.none { it is IrcEvent.Message || it is IrcEvent.Clear || it is IrcEvent.Delete }) return messages
        val next = ArrayList<ChatMessage>(LIMIT)
        for (i in (messages.size - LIMIT).coerceAtLeast(0) until messages.size) next.add(messages[i])
        for (event in events) {
            when (event) {
                is IrcEvent.Message -> if (next.none { it.id == event.value.id }) {
                    if (next.size == LIMIT) next.removeAt(0)
                    next.add(event.value)
                }
                is IrcEvent.Delete -> next.removeAll { it.id == event.id }
                is IrcEvent.Clear -> {
                    if (event.userId == null && event.nickname == null) next.clear()
                    else next.removeAll { message ->
                        if (event.userId != null && message.userId != null) message.userId == event.userId
                        else event.nickname != null && message.login.equals(event.nickname, ignoreCase = true)
                    }
                }
                else -> Unit
            }
        }
        return next
    }
}

internal object ChatPresentation {
    fun statusLabel(status: String, hasMessages: Boolean): String? = when {
        status.isBlank() || status == "Чат · только чтение" -> if (hasMessages) null else "Сообщений пока нет"
        else -> status
    }
}
