-- Ảnh tách khỏi users để các truy vấn issue/member không tải Base64 theo quan hệ User.
CREATE TABLE IF NOT EXISTS user_avatars (
    user_id integer PRIMARY KEY REFERENCES users(user_id) ON DELETE CASCADE,
    avatar_base64 text,
    version bigint NOT NULL DEFAULT 0 CHECK (version BETWEEN 0 AND 9007199254740991),
    updated_at timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_user_avatar_size CHECK (avatar_base64 IS NULL OR octet_length(avatar_base64) <= 174764)
);
