package com.example.jira.entity;

import jakarta.persistence.*;
import lombok.*;
import java.time.LocalDateTime;

/** Chỉ đọc ảnh khi cần; không tạo quan hệ eager từ User sang chuỗi Base64. */
@Entity @Table(name="user_avatars") @Getter @Setter @NoArgsConstructor
public class UserAvatar {
    @Id @Column(name="user_id") private Integer userId;
    @Column(name="avatar_base64",columnDefinition="text") private String avatarBase64;
    // Counter riêng của ảnh, tăng dưới khóa users; không thay auth_version hoặc phiên đăng nhập.
    @Column(nullable=false) private long version;
    @Column(name="updated_at",nullable=false) private LocalDateTime updatedAt;
}
