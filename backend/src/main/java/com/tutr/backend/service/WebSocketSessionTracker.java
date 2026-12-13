package com.tutr.backend.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Component
public class WebSocketSessionTracker {

    // userId → set of sessionIds (a user might connect from multiple devices)
    private final Map<Long, Set<String>> activeSessions = new ConcurrentHashMap<>();

    @EventListener
    public void onConnect(SessionConnectedEvent event) {
        log.info("🔵 SessionConnectedEvent FIRED");   // 👈 add this at the very top
        try {
            StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
            String sessionId = accessor.getSessionId();
            String user = accessor.getUser() != null ? accessor.getUser().getName() : null;
            log.info("🔵 Connect details: sessionId={}, user={}", sessionId, user);   // 👈 add

            if (user == null || sessionId == null) return;

            Long userId = Long.parseLong(user);
            activeSessions.computeIfAbsent(userId, k -> ConcurrentHashMap.newKeySet()).add(sessionId);
            log.info("🟢 User {} connected (session={}) — total sessions: {}",
                    userId, sessionId, activeSessions.get(userId).size());
        } catch (Exception e) {
            log.warn("Failed to track WS connect: {}", e.getMessage());
        }
    }

    @EventListener
    public void onDisconnect(SessionDisconnectEvent event) {
        try {
            StompHeaderAccessor accessor = StompHeaderAccessor.wrap(event.getMessage());
            String sessionId = accessor.getSessionId();
            String user = accessor.getUser() != null ? accessor.getUser().getName() : null;

            if (user == null || sessionId == null) return;

            Long userId = Long.parseLong(user);
            Set<String> sessions = activeSessions.get(userId);
            if (sessions != null) {
                sessions.remove(sessionId);
                if (sessions.isEmpty()) {
                    activeSessions.remove(userId);
                }
            }
            log.info("🔴 User {} disconnected (session={})", userId, sessionId);
        } catch (Exception e) {
            log.warn("Failed to track WS disconnect: {}", e.getMessage());
        }
    }

    public boolean isUserOnline(Long userId) {
        Set<String> sessions = activeSessions.get(userId);
        return sessions != null && !sessions.isEmpty();
    }

    public int getSessionCount(Long userId) {
        Set<String> sessions = activeSessions.get(userId);
        return sessions == null ? 0 : sessions.size();
    }
}