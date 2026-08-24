package com.rikkeipay.telemetry;

import io.langfuse.client.LangfuseClient;
import io.langfuse.client.model.Generation;
import io.langfuse.client.model.Trace;
import io.langfuse.client.model.Usage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;

@Service
public class ManualTokenUsageService {

    private static final Logger log = LoggerFactory.getLogger(ManualTokenUsageService.class);

    @Autowired
    private LangfuseClient langfuseClient;

    public String executeWithManualTokenTracking(
            String userId,
            String sessionId,
            String modelName,
            String promptText,
            Map<String, Object> userContext) {

        log.info("Initiating RAG trace with manual token telemetry for user: {}, model: {}", userId, modelName);

        Instant traceStart = Instant.now();
        Trace trace = langfuseClient.trace(new Trace()
                .name("rag-manual-token-trace")
                .userId(userId)
                .sessionId(sessionId)
                .input(promptText)
                .metadata(userContext));

        Instant retrievalStart = Instant.now();
        String retrievedContext = simulateVectorDbRetrieval(promptText);
        Instant retrievalEnd = Instant.now();

        trace.span("vector-db-retrieval")
             .startTime(retrievalStart)
             .endTime(retrievalEnd)
             .input(promptText)
             .output(retrievedContext);

        Instant genStart = Instant.now();
        String finalPrompt = promptText + "\nContext: " + retrievedContext;
        
        CustomLlmResponse response = callCustomLlmModel(modelName, finalPrompt);
        Instant genEnd = Instant.now();

        int promptTokens = response.getPromptTokens();
        int completionTokens = response.getCompletionTokens();
        int totalTokens = promptTokens + completionTokens;

        log.info("Manual Token Count calculated -> Prompt Tokens: {}, Completion Tokens: {}, Total: {}",
                promptTokens, completionTokens, totalTokens);

        Usage tokenUsage = new Usage()
                .input(promptTokens)
                .output(completionTokens)
                .total(totalTokens);

        trace.generation(new Generation()
                .name("custom-llm-generation")
                .model(modelName)
                .startTime(genStart)
                .endTime(genEnd)
                .prompt(finalPrompt)
                .completion(response.getText())
                .usage(tokenUsage)
                .metadata(Map.of(
                        "provider", "DeepSeek-Custom-Endpoint",
                        "temperature", 0.2,
                        "token_calculator", "CustomTiktokenWrapper"
                )));

        trace.output(response.getText());
        log.info("Completed RAG Trace. Total Latency: {}ms", Instant.now().toEpochMilli() - traceStart.toEpochMilli());

        return response.getText();
    }

    private String simulateVectorDbRetrieval(String query) {
        try {
            Thread.sleep(150);
        } catch (InterruptedException ignored) {}
        return "Số dư hiện tại của tài khoản là 10.000.000 VND. Hạn mức giao dịch tối đa là 500.000.000 VND/ngày.";
    }

    private CustomLlmResponse callCustomLlmModel(String model, String prompt) {
        try {
            Thread.sleep(850);
        } catch (InterruptedException ignored) {}

        int estimatedInputTokens = (int) (prompt.length() / 3.5);
        String answer = "Yêu cầu giao dịch của bạn đã được kiểm tra hợp lệ với số dư hiện tại.";
        int estimatedOutputTokens = (int) (answer.length() / 3.5);

        return new CustomLlmResponse(answer, estimatedInputTokens, estimatedOutputTokens);
    }

    public static class CustomLlmResponse {
        private final String text;
        private final int promptTokens;
        private final int completionTokens;

        public CustomLlmResponse(String text, int promptTokens, int completionTokens) {
            this.text = text;
            this.promptTokens = promptTokens;
            this.completionTokens = completionTokens;
        }

        public String getText() { return text; }
        public int getPromptTokens() { return promptTokens; }
        public int getCompletionTokens() { return completionTokens; }
    }
}
