package com.vladio.laundry.bot;

import com.vladio.laundry.config.LaundryProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.telegram.telegrambots.meta.TelegramBotsApi;
import org.telegram.telegrambots.meta.api.methods.commands.SetMyCommands;
import org.telegram.telegrambots.meta.api.methods.menubutton.SetChatMenuButton;
import org.telegram.telegrambots.meta.api.objects.commands.BotCommand;
import org.telegram.telegrambots.meta.api.objects.commands.scope.BotCommandScopeChat;
import org.telegram.telegrambots.meta.api.objects.commands.scope.BotCommandScopeDefault;
import org.telegram.telegrambots.meta.api.objects.menubutton.MenuButtonDefault;
import org.telegram.telegrambots.meta.api.objects.menubutton.MenuButtonWebApp;
import org.telegram.telegrambots.meta.api.objects.webapp.WebAppInfo;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

import java.util.ArrayList;
import java.util.List;

@Configuration
public class BotConfig {

    private static final Logger log = LoggerFactory.getLogger(BotConfig.class);

    /** Starts long polling and configures the bot's menu. Disabled in tests with {@code telegram.bot.enabled=false}. */
    @Bean
    @ConditionalOnProperty(value = "telegram.bot.enabled", matchIfMissing = true)
    public TelegramBotsApi telegramBotsApi(LaundryBot bot, LaundryProperties props) throws TelegramApiException {
        TelegramBotsApi api = new TelegramBotsApi(DefaultBotSession.class);
        api.registerBot(bot);
        configureMenu(bot, props);
        return api;
    }

    private void configureMenu(LaundryBot bot, LaundryProperties props) {
        List<BotCommand> userCommands = List.of(
                new BotCommand("start", "Меню"),
                new BotCommand("my", "Мої записи"),
                new BotCommand("help", "Розклад і ціни"));
        List<BotCommand> adminCommands = new ArrayList<>(userCommands);
        adminCommands.addAll(List.of(
                new BotCommand("admin", "Адмін-панель"),
                new BotCommand("today", "Записи на сьогодні"),
                new BotCommand("week", "Записи на тиждень"),
                new BotCommand("blocks", "Закриті слоти"),
                new BotCommand("users", "Користувачі"),
                new BotCommand("mono_jars", "ID банки Monobank")));
        try {
            bot.execute(new SetMyCommands(userCommands, new BotCommandScopeDefault(), null));
            for (long adminId : props.adminIds()) {
                bot.execute(new SetMyCommands(adminCommands, new BotCommandScopeChat(String.valueOf(adminId)), null));
            }
            bot.execute(SetChatMenuButton.builder()
                    .menuButton(props.miniAppEnabled()
                            ? MenuButtonWebApp.builder().text("Пральня").webAppInfo(new WebAppInfo(props.miniAppLink(""))).build()
                            : MenuButtonDefault.builder().build())
                    .build());
            log.info("Bot menu configured (Mini App: {})", props.miniAppEnabled() ? props.miniAppLink("") : "off");
        } catch (TelegramApiException e) {
            log.warn("Could not configure bot menu: {}", e.getMessage());
        }
    }
}
