package com.wisdom.wbs.dto;

/** The editor sends only the text and instructions explicitly chosen by the user. */
public record DocumentAiRequest(String action, String text, String instruction,
                                String targetLanguage, Boolean consent) {}
