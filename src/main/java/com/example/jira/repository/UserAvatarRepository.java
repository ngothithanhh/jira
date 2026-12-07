package com.example.jira.repository;
import com.example.jira.entity.UserAvatar;
import org.springframework.data.jpa.repository.JpaRepository;

/** Khóa ghi lấy trên users để cả lần tạo bản ghi avatar đầu tiên cũng được tuần tự hóa. */
public interface UserAvatarRepository extends JpaRepository<UserAvatar,Integer> { }
