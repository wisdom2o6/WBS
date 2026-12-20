package com.wisdom.wbs.repository;

import com.wisdom.wbs.entity.MessageReaction;
import com.wisdom.wbs.entity.MessageReactionId;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface MessageReactionRepository extends JpaRepository<MessageReaction, MessageReactionId> {
    @EntityGraph(attributePaths = {"user"})
    List<MessageReaction> findByIdMessageIdIn(List<UUID> messageIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM MessageReaction r WHERE r.id.messageId IN :messageIds")
    void deleteByIdMessageIdIn(@Param("messageIds") Collection<UUID> messageIds);
}