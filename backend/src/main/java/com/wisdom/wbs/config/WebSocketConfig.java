package com.wisdom.wbs.config;

import com.wisdom.wbs.entity.RoomDocument;
import com.wisdom.wbs.repository.RoomDocumentRepository;
import com.wisdom.wbs.security.JwtUtils;
import com.wisdom.wbs.security.RoomPermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private static final Pattern ROOM_DESTINATION =
            Pattern.compile("^/(?:topic|app)/room[/.]([0-9a-fA-F-]{36})(?:[/.].*)?$");
    private static final Pattern DOCUMENT_DESTINATION =
            Pattern.compile("^/(?:topic|app)/doc\\.([0-9a-fA-F-]{36})(?:\\..*)?$");

    private final JwtUtils jwtUtils;
    private final UserDetailsService userDetailsService;
    private final RoomPermissionService roomPermissionService;
    private final RoomDocumentRepository roomDocumentRepository;

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/topic", "/queue");
        registry.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        registry.addEndpoint("/ws-visual-workspace")
                .setAllowedOriginPatterns("*")
                .withSockJS();
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null) return message;
                if (StompCommand.CONNECT.equals(accessor.getCommand())) {
                    String authHeader = accessor.getFirstNativeHeader("Authorization");
                    if (authHeader == null || !authHeader.startsWith("Bearer ")) return null;
                    String token = authHeader.substring(7);
                    if (!jwtUtils.validateToken(token)) return null;
                    UserDetails user = userDetailsService.loadUserByUsername(jwtUtils.getUsernameFromToken(token));
                    accessor.setUser(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
                } else if (StompCommand.SUBSCRIBE.equals(accessor.getCommand())
                        || StompCommand.SEND.equals(accessor.getCommand())) {
                    if (accessor.getUser() == null
                            || !isAllowedDestination(accessor.getDestination(), accessor.getUser().getName(),
                            StompCommand.SEND.equals(accessor.getCommand()))) return null;
                }
                return message;
            }
        });
    }

    @Override
    public void configureClientOutboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null || accessor.getUser() == null
                        || accessor.getMessageType() != SimpMessageType.MESSAGE) return message;
                String destination = accessor.getDestination();
                if (!isRoomTopic(destination) && !isDocumentTopic(destination)) return message;
                return isAllowedDestination(destination, accessor.getUser().getName(), false) ? message : null;
            }
        });
    }

    private boolean isAllowedDestination(String destination, String username, boolean write) {
        if (destination == null) return false;
        if ("/user/queue/access-revoked".equals(destination)
                || "/user/queue/notifications".equals(destination)
                || "/topic/presence".equals(destination)) return true;

        Matcher room = ROOM_DESTINATION.matcher(destination);
        if (room.matches()) {
            UUID roomId = UUID.fromString(room.group(1));
            boolean cursor = destination.contains("cursor") || destination.contains("presence");
            return cursor || !write
                    ? roomPermissionService.canRead(roomId, username)
                    : roomPermissionService.canEdit(roomId, username);
        }

        Matcher document = DOCUMENT_DESTINATION.matcher(destination);
        if (document.matches()) {
            RoomDocument doc = roomDocumentRepository.findById(UUID.fromString(document.group(1))).orElse(null);
            if (doc == null) return false;
            if (doc.getRoomId() != null) {
                return write ? roomPermissionService.canEdit(doc.getRoomId(), username)
                        : roomPermissionService.canRead(doc.getRoomId(), username);
            }
            if (doc.getProjectId() != null) {
                return write ? roomPermissionService.canEditProject(doc.getProjectId(), username)
                        : roomPermissionService.canReadProject(doc.getProjectId(), username);
            }
            return write ? roomPermissionService.canEditWorkspace(doc.getWorkspaceId(), username)
                    : roomPermissionService.canReadWorkspace(doc.getWorkspaceId(), username);
        }
        return false;
    }

    private boolean isRoomTopic(String destination) {
        return destination != null && destination.startsWith("/topic/room");
    }

    private boolean isDocumentTopic(String destination) {
        return destination != null && destination.startsWith("/topic/doc.");
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(10 * 1024 * 1024);
        registration.setSendBufferSizeLimit(10 * 1024 * 1024);
        registration.setSendTimeLimit(20 * 1000);
    }
}
