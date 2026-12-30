package com.competitionpartner.common;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
public class ExceptionAdvice {
    @ExceptionHandler(org.springframework.web.multipart.MultipartException.class)
    ResponseEntity<ApiErrors.Body> multipart(org.springframework.web.multipart.MultipartException e,HttpServletRequest request) {
        // Servlet containers may wrap their size exception instead of Spring's subtype.
        for(Throwable cause=e;cause!=null;cause=cause.getCause()){
            String name=cause.getClass().getSimpleName();
            if(name.equals("FileSizeLimitExceededException")||name.equals("SizeLimitExceededException"))return tooLarge(request);
        }
        return ResponseEntity.badRequest().body(ApiErrors.body("INVALID_REQUEST","材料请求格式不正确",Map.of(),request));
    }
    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    ResponseEntity<ApiErrors.Body> tooLarge(HttpServletRequest request) {
        return ResponseEntity.status(413).body(ApiErrors.body("EVIDENCE_TOO_LARGE","材料单份最多10MB",Map.of(),request));
    }
    @ExceptionHandler({org.springframework.web.multipart.support.MissingServletRequestPartException.class,org.springframework.web.HttpMediaTypeNotSupportedException.class})
    ResponseEntity<ApiErrors.Body> invalidPart(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ApiErrors.body("INVALID_REQUEST","请核对材料文件和JSON元数据",Map.of(),request));
    }
    private static final Logger LOG = LoggerFactory.getLogger(ExceptionAdvice.class);
    @ExceptionHandler(ApiException.class)
    ResponseEntity<ApiErrors.Body> business(ApiException e, HttpServletRequest request) {
        return ResponseEntity.status(e.status()).body(ApiErrors.body(e.code(),e.getMessage(),Map.of(),request));
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ApiErrors.Body> validation(MethodArgumentNotValidException e, HttpServletRequest request) {
        Map<String,String> fields = new LinkedHashMap<>();
        e.getBindingResult().getFieldErrors().forEach(x -> fields.putIfAbsent(x.getField(), x.getDefaultMessage()));
        return ResponseEntity.badRequest().body(ApiErrors.body("VALIDATION_ERROR","请检查输入内容",fields,request));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ApiErrors.Body> malformed(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ApiErrors.body("INVALID_REQUEST","请求字段或格式不正确",Map.of(),request));
    }
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiErrors.Body> parameterType(HttpServletRequest request) {
        return ResponseEntity.badRequest().body(ApiErrors.body("INVALID_REQUEST","请求参数格式不正确",Map.of(),request));
    }
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiErrors.Body> authentication(HttpServletRequest request) {
        return ResponseEntity.status(401).body(ApiErrors.body("INVALID_CREDENTIALS","邮箱或密码不正确，或账号暂不可用",Map.of(),request));
    }
    @ExceptionHandler(NoResourceFoundException.class)
    ResponseEntity<ApiErrors.Body> missing(HttpServletRequest request) {
        return ResponseEntity.status(404).body(ApiErrors.body("NOT_FOUND","未找到该资源",Map.of(),request));
    }
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    ResponseEntity<ApiErrors.Body> method(HttpServletRequest request) {
        return ResponseEntity.status(405).body(ApiErrors.body("METHOD_NOT_ALLOWED","该接口不支持此操作",Map.of(),request));
    }
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiErrors.Body> unexpected(Exception e, HttpServletRequest request) {
        // Do not log exception messages, SQL parameters, submitted credentials or full request bodies.
        LOG.error("Unhandled error requestId={} type={}", request.getAttribute("requestId"), e.getClass().getSimpleName());
        return ResponseEntity.internalServerError().body(ApiErrors.body("INTERNAL_ERROR","服务暂时不可用，请稍后重试",Map.of(),request));
    }
}
