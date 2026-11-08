package com.fivepeople.secureview.analysis;

/** LLM 판정: 진짜 취약점 / 오탐 추정 / 판정 불가 */
public enum Verdict { TRUE_POSITIVE, LIKELY_FALSE_POSITIVE, UNDECIDED }
