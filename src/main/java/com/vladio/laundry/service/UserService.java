package com.vladio.laundry.service;

import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.repository.UserRepository;
import org.springframework.stereotype.Service;

@Service
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    /** Called on every bot interaction / Mini App request so names stay fresh. */
    public AppUser touch(long telegramId, String username, String firstName) {
        return users.upsert(telegramId, username, firstName);
    }
}
