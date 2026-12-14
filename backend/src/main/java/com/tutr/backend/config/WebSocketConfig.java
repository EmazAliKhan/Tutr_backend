package com.tutr.backend.config;

import com.tutr.backend.security.JwtUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.web.socket.config.annotation.*;
import org.springframework.context.annotation.Bean;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;
import java.security.Principal;

@Slf4j
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final WebSocketHandshakeInterceptor handshakeInterceptor;
    private final JwtUtil jwtUtil;

    public WebSocketConfig(WebSocketHandshakeInterceptor handshakeInterceptor,
                           JwtUtil jwtUtil) {
        this.handshakeInterceptor = handshakeInterceptor;
        this.jwtUtil = jwtUtil;
    }

    @Bean
    public ServletServerContainerFactoryBean createWebSocketContainer() {
        ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean() {
            @Override
            public void afterPropertiesSet() {
                try {
                    super.afterPropertiesSet();
                } catch (IllegalStateException e) {
                    log.warn("WebSocket container config skipped — no ServerContainer in ServletContext: {}",
                            e.getMessage());
                }
            }
        };
        container.setMaxTextMessageBufferSize(8192);
        container.setMaxBinaryMessageBufferSize(8192);
        container.setMaxSessionIdleTimeout(10000L);
        return container;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic", "/queue", "/user");
        config.setApplicationDestinationPrefixes("/app");
        config.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*")
                .setAllowedOrigins("*")
                .addInterceptors(handshakeInterceptor)
                .withSockJS()
                .setWebSocketEnabled(true);

        registry.addEndpoint("/ws-sockjs")
                .setAllowedOriginPatterns("*")
                .setAllowedOrigins("*")
                .addInterceptors(handshakeInterceptor)
                .withSockJS()
                .setWebSocketEnabled(true);
    }

    //  THIS IS THE MISSING PIECE — extract JWT from STOMP CONNECT, set user principal
    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor =
                        MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);

                if (accessor != null && StompCommand.CONNECT.equals(accessor.getCommand())) {
                    String authHeader = accessor.getFirstNativeHeader("Authorization");

                    log.info(" STOMP CONNECT — authHeader: {}",
                            authHeader != null ? "present" : "NULL");

                    if (authHeader != null && authHeader.startsWith("Bearer ")) {
                        String token = authHeader.substring(7);
                        try {
                            if (jwtUtil.isTokenValid(token)) {
                                Long userId = jwtUtil.extractUserId(token);
                                if (userId != null) {
                                    Principal principal = () -> userId.toString();
                                    accessor.setUser(principal);
                                    log.info(" STOMP auth OK — userId={}", userId);
                                } else {
                                    log.warn(" STOMP — userId null in token");
                                }
                            } else {
                                log.warn(" STOMP — invalid token");
                            }
                        } catch (Exception e) {
                            log.warn(" STOMP auth error: {}", e.getMessage());
                        }
                    } else {
                        log.warn(" STOMP — no Bearer token in header");
                    }
                }
                return message;
            }
        });
    }
}