package com.vladio.laundry.security;

import com.vladio.laundry.config.LaundryProperties;
import com.vladio.laundry.domain.AppUser;
import com.vladio.laundry.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.cors.CorsUtils;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Authenticates Mini App API calls: the frontend sends {@code Authorization: tma <initData>},
 * signed by Telegram with the bot token. Admin endpoints additionally require an admin id.
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    public static final String USER_ATTR = "laundry.user";
    private static final String PREFIX = "tma ";

    private final TelegramInitDataValidator validator;
    private final UserService users;
    private final LaundryProperties props;

    public AuthInterceptor(TelegramInitDataValidator validator, UserService users, LaundryProperties props) {
        this.validator = validator;
        this.users = users;
        this.props = props;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        if (CorsUtils.isPreFlightRequest(request)) {
            return true; // browsers send CORS preflights without credentials
        }
        String header = request.getHeader("Authorization");
        var tgUser = header != null && header.startsWith(PREFIX)
                ? validator.validate(header.substring(PREFIX.length()))
                : java.util.Optional.<TelegramInitDataValidator.TelegramUser>empty();
        if (tgUser.isEmpty()) {
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Open this page from the Telegram bot");
            return false;
        }
        var t = tgUser.get();
        AppUser user = users.touch(t.id(), t.username(), t.firstName());
        if (request.getRequestURI().startsWith("/api/admin/") && !props.isAdmin(user.telegramId())) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return false;
        }
        request.setAttribute(USER_ATTR, user);
        return true;
    }
}
