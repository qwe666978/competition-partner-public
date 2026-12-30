package com.competitionpartner.modules.notification.controller;

import com.competitionpartner.common.*;
import com.competitionpartner.modules.notification.dto.NotificationDtos.*;
import com.competitionpartner.modules.notification.service.NotificationService;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService service;
    public NotificationController(NotificationService service) { this.service=service; }
    @GetMapping("/unread-count")
    public ApiResponse<Long> unreadCount(Authentication authentication, @RequestParam java.util.Map<String,String> query) {
        if (!query.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","未读计数不接受查询参数");
        return ApiResponse.of(service.unreadCount(Long.parseLong(authentication.getName())));
    }
    @GetMapping public ApiResponse<Page> list(Authentication authentication,@RequestParam(defaultValue="1") int page,
        @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="false") boolean unreadOnly) {
        return ApiResponse.of(service.list(Long.parseLong(authentication.getName()),page,size,unreadOnly));
    }
    @PutMapping("/{id}/read") public ApiResponse<ReadResult> read(Authentication authentication,@PathVariable String id,
        @RequestBody(required=false) String body) {
        if (body!=null && !body.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","该操作不接受请求正文");
        return ApiResponse.of(service.read(Long.parseLong(authentication.getName()),notificationId(id)));
    }
    @PutMapping("/{id}/read-through")
    public ApiResponse<Integer> readThrough(Authentication authentication,@PathVariable String id,
        @RequestParam java.util.Map<String,String> query,@RequestBody(required=false) String body) {
        if (!query.isEmpty() || (body!=null && !body.isBlank()))
            throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","仅接受路径中的通知编号");
        return ApiResponse.of(service.readThrough(Long.parseLong(authentication.getName()),notificationId(id)));
    }
    private static long notificationId(String id) {
        try {
            if (!id.matches("[1-9][0-9]{0,18}")) throw new NumberFormatException();
            return Long.parseLong(id);
        } catch (NumberFormatException e) { throw new ApiException(HttpStatus.BAD_REQUEST,"INVALID_REQUEST","通知编号格式不正确"); }
    }
}
