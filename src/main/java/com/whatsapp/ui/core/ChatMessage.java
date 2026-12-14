package com.whatsapp.ui.core;

import java.time.LocalDateTime;

/**
 * A message as displayed in the UI.
 * contactPhone = the other participant of the conversation.
 * mine = true if I sent it.
 */
public record ChatMessage(String contactPhone, String text, LocalDateTime time, boolean mine) {
}
