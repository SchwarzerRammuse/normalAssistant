package com.normalassistant.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import com.normalassistant.auth.AuthException;
import com.normalassistant.conversation.ConversationNotFoundException;
import com.normalassistant.conversation.TokenQuotaExceededException;
import com.normalassistant.document.DocumentException;
import com.normalassistant.generation.ChatGenerationException;
import com.normalassistant.indexing.QdrantAdminException;
import com.normalassistant.indexing.VectorIndexException;
import com.normalassistant.rerank.RerankException;
import com.normalassistant.retrieval.RetrievalException;
import com.normalassistant.web.dto.ApiErrorResponse;

/** Web API 统一异常处理。 */
@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(AuthException.class)
    public ResponseEntity<ApiErrorResponse> handleAuth(AuthException ex) {
        return ResponseEntity.status(ex.kind().httpStatus())
                .body(new ApiErrorResponse(ex.kind().code(), ex.getMessage()));
    }

    @ExceptionHandler(DocumentException.class)
    public ResponseEntity<ApiErrorResponse> handleDocument(DocumentException ex) {
        return ResponseEntity.status(ex.kind().httpStatus())
                .body(new ApiErrorResponse(ex.kind().code(), ex.getMessage()));
    }

    @ExceptionHandler(ConversationNotFoundException.class)
    public ResponseEntity<ApiErrorResponse> handleConversationNotFound(ConversationNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiErrorResponse("CONVERSATION_NOT_FOUND", ex.getMessage()));
    }

    @ExceptionHandler(TokenQuotaExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleQuota(TokenQuotaExceededException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(new ApiErrorResponse("TOKEN_QUOTA_EXCEEDED", ex.getMessage()));
    }

    @ExceptionHandler(ChatGenerationException.class)
    public ResponseEntity<ApiErrorResponse> handleGenerationFailure(ChatGenerationException ex) {
        log.warn("大模型生成失败: {}", ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new ApiErrorResponse("UPSTREAM_ERROR", "生成回答失败，请稍后重试"));
    }

    @ExceptionHandler({
            QdrantAdminException.class,
            VectorIndexException.class,
            RetrievalException.class,
            RerankException.class
    })
    public ResponseEntity<ApiErrorResponse> handleDependencyFailure(RuntimeException ex) {
        log.warn("检索/向量依赖调用失败: {}", ex.getMessage(), ex);
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(new ApiErrorResponse("DEPENDENCY_ERROR", ex.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new ApiErrorResponse("UPLOAD_TOO_LARGE", "上传文件超过大小限制"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        FieldError fieldError = ex.getBindingResult().getFieldError();
        String message = fieldError == null
                ? "请求参数不合法"
                : fieldError.getField() + " " + fieldError.getDefaultMessage();
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse("VALIDATION_ERROR", message));
    }

    @ExceptionHandler({
            IllegalArgumentException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class
    })
    public ResponseEntity<ApiErrorResponse> handleBadRequest(Exception ex) {
        String message = ex instanceof IllegalArgumentException
                ? ex.getMessage()
                : "请求参数格式不正确";
        return ResponseEntity.badRequest()
                .body(new ApiErrorResponse("BAD_REQUEST", message));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorResponse> handleUnknown(Exception ex) {
        log.error("未处理异常", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorResponse("INTERNAL_ERROR", "服务器内部错误"));
    }
}
