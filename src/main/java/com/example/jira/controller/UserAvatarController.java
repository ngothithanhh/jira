package com.example.jira.controller;

import com.example.jira.dto.account.AvatarRequests;
import com.example.jira.service.impl.UserAvatarService;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;

@RestController @RequiredArgsConstructor
public class UserAvatarController {
    private final UserAvatarService service;
    private final ObjectMapper mapper;

    /** API đọc không phát tán ảnh qua shared cache; service kiểm scope trước khi trả Base64. */
    @GetMapping("/api/users/{userId}/avatar")
    public ResponseEntity<AvatarRequests.Response> read(@PathVariable int userId,@RequestParam(required=false) Integer projectId){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy("Authorization").body(service.read(userId,projectId));
    }
    /** Đếm byte thực trước parse JSON, không tin Content-Length; ID actor không nhận từ body. */
    @PutMapping(value="/api/account/avatar",consumes=MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AvatarRequests.Response> save(HttpServletRequest request)throws IOException{
        byte[] bytes=request.getInputStream().readNBytes(AvatarRequests.MAX_BODY_BYTES+1);
        if(bytes.length>AvatarRequests.MAX_BODY_BYTES)throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,"Ảnh gửi lên quá lớn");
        JsonNode input;
        try{input=mapper.reader().with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(bytes);}
        catch(IOException error){throw invalid();}
        if(input==null||!input.isObject()||input.size()!=2||!input.has("imageBase64")||!input.has("expectedVersion")||!input.get("imageBase64").isTextual()
                ||!input.get("expectedVersion").isIntegralNumber()||!input.get("expectedVersion").canConvertToLong())throw invalid();
        var body=new AvatarRequests.Save(input.get("imageBase64").textValue(),input.get("expectedVersion").longValue());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.save(body));
    }
    /** Xóa ảnh hiện tại theo snapshot, không xóa user hoặc hàng version. */
    @DeleteMapping("/api/account/avatar") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void clear(@RequestParam Long expectedVersion){service.clear(expectedVersion);}
    /** Lỗi DB/audit đã rollback không phải lỗi JWT; trả503 tại controller để không qua error-dispatch thành401.
     * Chỉ áp dụng API avatar, không thay cách xử lý các chức năng khác và không trả SQL/Base64 ra client.
     */
    @ExceptionHandler({org.springframework.dao.DataAccessException.class,org.springframework.transaction.TransactionException.class})
    public ResponseEntity<com.example.jira.exception.ApiError> databaseUnavailable(RuntimeException failure){
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore())
                .body(com.example.jira.exception.ApiError.of(HttpStatus.SERVICE_UNAVAILABLE,"Chưa lưu hoặc đọc được ảnh. Hãy tải lại trang để kiểm tra."));
    }
    private ResponseStatusException invalid(){return new ResponseStatusException(HttpStatus.BAD_REQUEST,"Chỉ nhận ảnh và expectedVersion hợp lệ");}
}
