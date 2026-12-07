package com.example.jira.dto.account;

public final class AvatarRequests {
    public static final long MAX_VERSION=9007199254740991L;
    public static final int MAX_IMAGE_BYTES=128*1024;
    public static final int MAX_BODY_BYTES=192*1024;
    public static final String PREFIX="data:image/jpeg;base64,";
    private AvatarRequests() { }
    public record Save(String imageBase64,Long expectedVersion) { }
    public record Response(int userId,String avatarBase64,long version) { }
}
