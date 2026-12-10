package com.example.softwareproject.explanation;

import java.time.Duration;

/** The model, served by a local Ollama. Section 11.3. */
public class OllamaExplanationModel implements ExplanationModel {

    public OllamaExplanationModel(String baseUrl, String model, Duration connectTimeout, Duration readTimeout) {
    }

    @Override
    public String name() {
        throw new UnsupportedOperationException("not implemented");
    }

    @Override
    public String generate(String prompt) throws ModelUnavailableException {
        throw new UnsupportedOperationException("not implemented");
    }
}
