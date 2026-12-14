package com.xilitai.parse;

public record ParseCandidate(int charStart, int charEnd, double confidence, String reason) {
}