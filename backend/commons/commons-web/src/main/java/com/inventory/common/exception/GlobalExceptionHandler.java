package com.inventory.common.exception;

import com.inventory.common.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** 统一 HTTP 异常响应。 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException e) {
        log.warn("业务异常：{}", e.getMessage());
        HttpStatus status = ErrorCode.SERVICE_UNAVAILABLE.getCode().equals(e.getCode()) ? HttpStatus.SERVICE_UNAVAILABLE
                : ErrorCode.TOO_MANY_REQUESTS.getCode().equals(e.getCode()) ? HttpStatus.TOO_MANY_REQUESTS : HttpStatus.OK;
        return ResponseEntity.status(status).body(Result.fail(e.getCode(), e.getMessage()));
    }
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public Result<Void> handleValidationException(MethodArgumentNotValidException e) {
        String message = e.getBindingResult().getFieldError() == null ? "参数校验失败" : e.getBindingResult().getFieldError().getDefaultMessage();
        return Result.fail(ErrorCode.PARAM_ERROR.getCode(), message);
    }
    @ExceptionHandler(DuplicateKeyException.class)
    public Result<Void> handleDuplicateKeyException(DuplicateKeyException e) {
        log.warn("数据库唯一约束冲突");
        return Result.fail(ErrorCode.BUSINESS_CONFLICT.getCode(), ErrorCode.BUSINESS_CONFLICT.getMessage());
    }
    @ExceptionHandler({BindException.class, TypeMismatchException.class})
    public Result<Void> handleQueryBindingException(Exception e) {
        return Result.fail(ErrorCode.PARAM_ERROR.getCode(), "查询参数格式错误，请检查日期、页码和每页条数");
    }
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Result<Void>> handlePersistenceException(RuntimeException e) {
        for (Throwable cause = e; cause != null; cause = cause.getCause()) {
            if (cause instanceof BusinessException businessException) return handleBusinessException(businessException);
        }
        return ResponseEntity.ok(handleException(e));
    }
    @ExceptionHandler(Exception.class)
    public Result<Void> handleException(Exception e) {
        log.error("系统异常", e);
        return Result.fail(ErrorCode.INTERNAL_ERROR.getCode(), "系统繁忙，请稍后重试");
    }
}
