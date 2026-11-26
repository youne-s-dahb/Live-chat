package com.livechat.model;

public class Member {
    private final String name;
    private final int avatarResId;

    public Member(String name, int avatarResId) {
        this.name = name;
        this.avatarResId = avatarResId;
    }

    public String getName() { return name; }
    public int getAvatarResId() { return avatarResId; }
}
