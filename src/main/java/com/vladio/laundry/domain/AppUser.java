package com.vladio.laundry.domain;

public record AppUser(long telegramId, String username, String firstName, boolean banned) {

    /** "Name (@username)" for admin-facing messages. */
    public String displayName() {
        String name = firstName == null || firstName.isBlank() ? "id" + telegramId : firstName;
        return username == null || username.isBlank() ? name : name + " (@" + username + ")";
    }
}
