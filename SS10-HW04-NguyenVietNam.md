# BÀI THỰC HÀNH 4: GIÁM SÁT CHI PHÍ & PHÂN TÍCH LATENCY CHO RIKKEIPAY

## 1. CƠ CHẾ TOKEN & COST TRACKING VÀ CẤU HÌNH BẢNG GIÁ MODEL TRÊN LANGFUSE

### 1.1. Cơ Chế Langfuse Tự Động Đếm Token
Langfuse theo dõi lượng token tiêu thụ dựa trên hai phương thức:
1. **Tự động trích xuất (Automatic Metadata Extraction):**
   - Khi ứng dụng Java gọi LLM API qua Spring AI / LangChain4j / OpenAI Client, kết quả phản hồi từ Provider (như OpenAI, Google Vertex, DeepSeek) trả về đối tượng `Usage` metadata chứa `prompt_tokens` (input), `completion_tokens` (output), và `total_tokens`.
   - Tracing SDK của Langfuse tự động lắng nghe và trích xuất thông tin này đưa vào bản ghi `Generation`.
2. **Theo dõi qua Tokenizer tích hợp:**
   - Trường hợp Provider không trả về số token (như Streaming mode hoặc Custom Local LLM), Langfuse Web/Worker tự động chạy thuật toán đếm token dựa trên tokenizer được thiết lập cho model đó (ví dụ `cl100k_base` / `o200k_base`).

---

### 1.2. Cơ Chế Ánh Xạ Bảng Giá (Model Pricing Engine)
Công thức tính toán tổng chi phí cho mỗi lượt gọi AI trên Langfuse:
$$\text{Cost} = \left(\frac{\text{Input Tokens}}{1,000,000} \times \text{Price}_{\text{input}}\right) + \left(\frac{\text{Output Tokens}}{1,000,000} \times \text{Price}_{\text{output}}\right) + \text{Base Request Fee}$$

---

### 1.3. Hướng Dẫn Chi Tiết Cấu Hình Bảng Giá Tùy Chỉnh (Custom Model Prices) Trên Langfuse Dashboard:

#### Các bước thực hiện trên giao diện Web Langfuse:
1. Truy cập Langfuse Dashboard -> Vào mục **Project Settings** -> chọn tab **Models**.
2. Nhấn vào nút **"+ Add Model Price"**.
3. Cấu hình các thông số bảng giá cho mô hình mong muốn:
   - **Model Name / Match Pattern:** Tên định danh model được ghi nhận trong Trace (hỗ trợ Regex Pattern, ví dụ: `gemini-2.5-flash.*` hoặc `deepseek-v3.*`).
   - **Unit:** `TOKENS` (tính theo 1.000.000 tokens hoặc 1.000 tokens).
   - **Input Price:** Chi phí 1M Input Tokens ($ USD).
   - **Output Price:** Chi phí 1M Output Tokens ($ USD).
   - **Start Date:** Thời gian áp dụng hiệu lực.

#### Bảng so sánh chi tiết & Báo cáo Ban Giám đốc RikkeiPay giữa Gemini-2.5-Flash vs DeepSeek-V3:

| Thông số so sánh | Mô hình Google Gemini-2.5-Flash | Mô hình DeepSeek-V3 |
| :--- | :--- | :--- |
| **Giá 1M Input Tokens** | **$0.075 USD** | **$0.14 USD** (Cache Miss) / **$0.014 USD** (Cache Hit) |
| **Giá 1M Output Tokens** | **$0.300 USD** | **$0.280 USD** |
| **Tốc độ phản hồi (Latency Avg)** | ~300ms - 500ms (Cực nhanh) | ~600ms - 1000ms |
| **Hỗ trợ Prompt Caching** | Có (tính theo dung lượng lưu trữ) | Tự động Caching 90% chi phí Input |

#### 📊 Bài toán ước tính chi phí cho 1.000.000 lượt giao dịch/tháng tại RikkeiPay:
*(Giả định trung bình 1 lượt giao dịch có 500 Input Tokens và 150 Output Tokens)*

1. **Chi phí khi sử dụng Gemini-2.5-Flash:**
   - Input Cost: $1,000,000 \times 500 \times \frac{0.075}{1,000,000} = \$37.50$
   - Output Cost: $1,000,000 \times 150 \times \frac{0.300}{1,000,000} = \$45.00$
   - **Tổng chi phí hàng tháng:** **$82.50 USD** (~2.100.000 VNĐ)

2. **Chi phí khi sử dụng DeepSeek-V3 (Tỉ lệ Prompt Cache Hit = 50%):**
   - Input Cost (Miss 50%): $500,000 \times 500 \times \frac{0.14}{1,000,000} = \$35.00$
   - Input Cost (Hit 50%): $500,000 \times 500 \times \frac{0.014}{1,000,000} = \$3.50$
   - Output Cost: $1,000,000 \times 150 \times \frac{0.280}{1,000,000} = \$42.00$
   - **Tổng chi phí hàng tháng:** **$80.50 USD** (~2.050.000 VNĐ)

> [!TIP]
> **Khuyến nghị cho Ban Giám đốc RikkeiPay:**
> - Đối với các tác vụ chuyển tiền trực tiếp phản hồi nhanh (Real-time Assistant Chat), nên ưu tiên **Gemini-2.5-Flash** nhờ tốc độ phản hồi cực nhanh (Latency thấp) và chi phí tương đương.
> - Đối với các tác vụ RAG hỏi đáp tài chính ngân hàng có System Prompt dài và cố định (tận dụng Prompt Cache Hit cao > 70%), nên sử dụng **DeepSeek-V3** để tiết kiệm chi phí tối đa.

---

## 2. HƯỚNG DẪN PHÂN TÍCH BIỂU ĐỒ LATENCY & XÁC ĐỊNH BOTTLENECK TRONG RAG

### 2.1. Cấu Trúc Trace Waterfall Của Cuộc Gọi RAG
Trong kiến trúc RAG (Retrieval-Augmented Generation), một cuộc gọi của khách hàng bao gồm nhiều bước con (Spans). Tracing Waterfall trên Langfuse giúp trực quan hóa thời gian thực thi của từng bước:

```
[Trace: rag-banking-qa] -----------------------------------------------------> Total Duration: 2450ms
  ├── [Span: text-embedding] (Tạo Vector Embedding) ------------------------> 120ms
  ├── [Span: vector-db-retrieval] (Truy vấn Qdrant / PGVector) --------------> 1180ms  <-- 🚨 BOTTLENECK!
  ├── [Span: prompt-assembly] (Ghép Context & Template) ---------------------> 15ms
  └── [Generation: llm-answer-generation] (Gọi Gemini API) -----------------> 1135ms (TTFT: 320ms)
```

---

### 2.2. Quy Trình 2 Bước Xác Định Nút Thắt Cổ Chai (Bottleneck) Trên Langfuse Dashboard:

#### 🟢 Bước 1: Phân Tích Tỉ Lệ Duration Trực Quan Trên Waterfall Graph
Vào Langfuse -> **Traces** -> Mở chi tiết 1 Trace bị chậm (High Latency):

- **Trường hợp A: Bottleneck do Vector Database (Retrieval Bottleneck)**
  - **Dấu hiệu:** Span `vector-db-retrieval` chiếm tỷ trọng **> 50% tổng thời gian** Trace.
  - **Nguyên nhân chính:**
    1. CSDL Vector thiếu chỉ mục tìm kiếm không gian (Chưa tạo HNSW index hoặc IVF index).
    2. Tham số `Top-K` lấy quá lớn ($K > 20$), trả về quá nhiều tài liệu rác.
    3. Độ trễ mạng (Network Latency) giữa App Server và Vector Database Server.
  - **Giải pháp xử lý:**
    - Đánh chỉ mục HNSW cho Vector DB.
    - Giảm $K$ xuống 3 - 5 đoạn văn bản liên quan nhất (Semantic Top-K).
    - Cấu hình Redis Semantic Caching cho các truy vấn phổ biến.

- **Trường hợp B: Bottleneck do LLM Generation (Generation Bottleneck)**
  - **Dấu hiệu:** `Generation` span chiếm tỷ trọng **> 70 - 80% tổng thời gian** Trace.
  - **Phân tích chuyên sâu qua 2 chỉ số trên Langfuse:**
    1. **Time To First Token (TTFT):** Thời gian chờ từ khi gửi prompt đến khi nhận token đầu tiên.
       - *TTFT cao (>1000ms):* Do Prompt quá dài (Context Bloat) làm LLM mất nhiều thời gian xử lý Prefill Phase, hoặc do LLM Provider quá tải.
    2. **Tokens per Second (TPS / Generation Speed):** Tốc độ trả token của LLM.
       - *TPS thấp (<15 tokens/sec):* Mô hình quá nặng (ví dụ DeepSeek R1 reasoning) hoặc mạng bị thắt cổ chai.
  - **Giải pháp xử lý:**
    - Sử dụng kỹ thuật Nén Ngữ Cảnh (Context Compression / Reranking) loại bỏ tài liệu thừa trước khi gửi LLM.
    - Kích hoạt cơ chế **Streaming Response** (SSE / WebSocket) để cải thiện trải nghiệm người dùng (giảm cảm giác chờ đợi).
    - Chuyển đổi sang mô hình có Latency thấp hơn như `Gemini 2.5 Flash`.

---

## 3. MÃ NGUỒN JAVA GỬI TOKEN USAGE THỦ CÔNG SANG LANGFUSE

Khi sử dụng các Custom Local Model (như Llama 3 fine-tuned nội bộ) hoặc endpoint LLM 3rd-party không chuẩn hóa metadata token, ta cần tự đếm token và đẩy thông số sang Langfuse qua đối tượng `Usage`.

Mã nguồn đầy đủ nằm trong thư mục [`d:\IT213\SS10\Bai4\src\main\java\com\rikkeipay\telemetry\ManualTokenUsageService.java`](file:///d:/IT213/SS10/Bai4/src/main/java/com/rikkeipay/telemetry/ManualTokenUsageService.java):

```java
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
                .metadata(Map.of("provider", "DeepSeek-Custom-Endpoint")));

        trace.output(response.getText());
        return response.getText();
    }

    private String simulateVectorDbRetrieval(String query) {
        try { Thread.sleep(150); } catch (InterruptedException ignored) {}
        return "Số dư hiện tại là 10.000.000 VND. Hạn mức giao dịch 500.000.000 VND/ngày.";
    }

    private CustomLlmResponse callCustomLlmModel(String model, String prompt) {
        try { Thread.sleep(850); } catch (InterruptedException ignored) {}
        int estimatedInputTokens = (int) (prompt.length() / 3.5);
        String answer = "Yêu cầu giao dịch của bạn đã được kiểm tra hợp lệ.";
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
```
