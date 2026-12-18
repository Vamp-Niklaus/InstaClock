package com.instalarm.app;

import java.util.ArrayList;
import java.util.List;

public class SyntaxQuestion {
    public String id;
    public String conceptId;
    public String language;
    public String languageLabel;
    public String topic;
    public String difficulty;
    public String prompt;
    public String codeContext;
    public List<String> options = new ArrayList<>();
    public int correctIndex;
    public String explanation;

    // Local/synced stats for active user
    public int timesAsked;
    public int timesWrong;
    public int timesCorrect;
    public long lastAskedAt;
    public long lastCorrectAt;
    public boolean isRetryInSession = false;
}
