package com.surveyassistant.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AnalyzerTest {
    @Test fun captchaPausesAndKeepsNothing() {
        val a = Analyzer.analyze("Please confirm\nI'm not a robot")
        assertEquals(PauseReason.CAPTCHA, a.pause)
        assertEquals("", a.cleanText)
    }

    @Test fun passwordScreenPauses() {
        assertEquals(PauseReason.SENSITIVE, Analyzer.analyze("Sign in\nPassword").pause)
    }

    @Test fun openEndedQuestion() {
        val a = Analyzer.analyze("What do you think this brand could improve?\nNext")
        assertEquals(QuestionType.OPEN_ENDED, a.type)
        assertEquals("What do you think this brand could improve?", a.question)
    }

    @Test fun attentionCheck() {
        val a = Analyzer.analyze("For quality purposes, choose the answer Somewhat Disagree.\nStrongly Agree\nSomewhat Disagree")
        assertEquals(QuestionType.ATTENTION_CHECK, a.type)
    }

    @Test fun scaleQuestion() {
        val a = Analyzer.analyze("Do you like it?\nStrongly agree\nSomewhat agree\nStrongly disagree")
        assertEquals(QuestionType.SCALE, a.type)
        assertEquals(3, a.choices.size)
    }

    @Test fun redaction() {
        val text = Analyzer.redact("me@example.com +1 555 123 4567")
        assertFalse(text.contains("example"))
        assertFalse(text.contains("4567"))
    }
}
