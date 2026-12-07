package com.example.jira.service.impl;

import com.example.jira.dto.account.AvatarRequests;
import com.example.jira.entity.*;
import com.example.jira.enums.*;
import com.example.jira.repository.*;
import com.example.jira.security.*;
import com.example.jira.service.AuditLogService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDateTime;
import java.util.Objects;

@Service @RequiredArgsConstructor
public class UserAvatarService {
    private final UserRepository users;
    private final UserAvatarRepository avatars;
    private final ProjectMemberRepository members;
    private final ProjectRepository projects;
    private final GlobalSecurity global;
    private final ProjectSecurity security;
    private final EntityManager entityManager;
    private final AvatarImageCodec codec;
    private final AuditLogService audit;

    /** target là users.user_id; ngoài chính mình/admin cần VIEW_PROJECT và target là member/lead của projectId.
     * Chỉ sau kiểm quyền mới đọc bảng user_avatars; chưa có ảnh trả null/version0 để FE hiện chữ.
     */
    @Transactional(readOnly=true)
    public AvatarRequests.Response read(int target,Integer projectId){
        if(target<1||projectId!=null&&projectId<1)throw error(HttpStatus.BAD_REQUEST,"ID không hợp lệ");
        int actor=global.currentUserId();
        if(actor!=target&&!global.isSystemAdmin()){
            if(projectId==null)throw new AccessDeniedException("Cần dự án để xác nhận quyền xem ảnh");
            security.requirePermission(projectId,PermissionName.VIEW_PROJECT);
            boolean member=members.findByProject_ProjectIdAndUser_UserId(projectId,target).isPresent();
            boolean lead=projects.findById(projectId).map(p->p.getLead()!=null&&p.getLead().getUserId()==target).orElse(false);
            if(!member&&!lead)throw new AccessDeniedException("Người dùng không thuộc dự án này");
        }
        if(!users.existsById(target))throw error(HttpStatus.NOT_FOUND,"Không tìm thấy người dùng");
        return response(target,avatars.findById(target).orElse(null));
    }

    /** Actor lấy từ JWT; khóa/refresh users trước so avatar version để hai lượt tạo ảnh đầu không cùng thắng.
     * Ảnh và counter/audit cùng transaction; tên, role, email và auth_version không bị thay đổi.
     */
    @Transactional
    public AvatarRequests.Response save(AvatarRequests.Save request){
        if(request==null)throw error(HttpStatus.BAD_REQUEST,"Thiếu ảnh đại diện");
        checkVersion(request.expectedVersion());String normalized=codec.normalize(request.imageBase64());
        User user=lockCurrent();int id=user.getUserId();UserAvatar avatar=avatars.findById(id).orElse(null);
        compare(avatar,request.expectedVersion());
        // Gửi lại chính ảnh đang lưu hoặc cùng pixel chuẩn hóa là no-op, không tăng counter hay ghi audit trùng.
        if(avatar!=null&&(Objects.equals(avatar.getAvatarBase64(),normalized)||Objects.equals(AvatarRequests.PREFIX+avatar.getAvatarBase64(),request.imageBase64())))return response(id,avatar);
        if(avatar==null){avatar=new UserAvatar();avatar.setUserId(id);}
        bump(avatar);avatar.setAvatarBase64(normalized);avatar.setUpdatedAt(LocalDateTime.now());avatars.save(avatar);
        audit.logAction("UPDATE_AVATAR",EntityType.USER,id,"Cập nhật ảnh đại diện");return response(id,avatar);
    }

    /** Gỡ chỉ đặt Base64=null; giữ hàng và version tăng để bản nháp cũ không ghi lại ảnh sau khi đã gỡ. */
    @Transactional
    public void clear(Long expectedVersion){
        checkVersion(expectedVersion);int id=lockCurrent().getUserId();var avatar=avatars.findById(id).orElse(null);compare(avatar,expectedVersion);
        if(avatar==null||avatar.getAvatarBase64()==null)return;
        bump(avatar);avatar.setAvatarBase64(null);avatar.setUpdatedAt(LocalDateTime.now());avatars.save(avatar);
        audit.logAction("REMOVE_AVATAR",EntityType.USER,id,"Gỡ ảnh đại diện");
    }
    /** Khóa cùng hàng với đổi mật khẩu/khóa user; user đã disabled sau lúc chờ không được lưu ảnh. */
    private User lockCurrent(){
        var user=users.findByIdForUpdate(global.currentUserId()).orElseThrow(()->error(HttpStatus.NOT_FOUND,"Không tìm thấy người dùng"));
        entityManager.refresh(user);if(!user.isEnabled())throw error(HttpStatus.UNAUTHORIZED,"Tài khoản đã bị khóa");return user;
    }
    private void checkVersion(Long version){if(version==null||version<0||version>AvatarRequests.MAX_VERSION)throw error(HttpStatus.BAD_REQUEST,"Phiên bản ảnh không hợp lệ");}
    private void compare(UserAvatar avatar,long expected){if((avatar==null?0:avatar.getVersion())!=expected)throw error(HttpStatus.CONFLICT,"Ảnh đã thay đổi. Hãy tải lại trước khi lưu");}
    private void bump(UserAvatar avatar){if(avatar.getVersion()>=AvatarRequests.MAX_VERSION)throw error(HttpStatus.CONFLICT,"Không thể tăng phiên bản ảnh");avatar.setVersion(avatar.getVersion()+1);}
    private AvatarRequests.Response response(int id,UserAvatar avatar){return new AvatarRequests.Response(id,avatar==null||avatar.getAvatarBase64()==null?null:AvatarRequests.PREFIX+avatar.getAvatarBase64(),avatar==null?0:avatar.getVersion());}
    private ResponseStatusException error(HttpStatus status,String message){return new ResponseStatusException(status,message);}
}
