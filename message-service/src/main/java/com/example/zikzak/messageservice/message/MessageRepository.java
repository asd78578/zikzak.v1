package com.example.zikzak.messageservice.message;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface MessageRepository extends JpaRepository<Message, Long> {

    Page<Message> findByChatId(
            Long chatId,
            Pageable pageable
    );

    @Query(value = """
            SELECT * FROM messages
            WHERE chat_id = :chatId
            ORDER BY created_at DESC, id DESC
            LIMIT :rowLimit
            """, nativeQuery = true)
    List<Message> newest(@Param("chatId") Long chatId,
                         @Param("rowLimit") int rowLimit);

    @Query(value = """
            SELECT * FROM messages
            WHERE chat_id = :chatId
              AND (created_at, id) < (:beforeTime, :beforeId)
            ORDER BY created_at DESC, id DESC
            LIMIT :rowLimit
            """, nativeQuery = true)
    List<Message> olderThan(@Param("chatId") Long chatId,
                            @Param("beforeTime") OffsetDateTime beforeTime,
                            @Param("beforeId") Long beforeId,
                            @Param("rowLimit") int rowLimit);

    Optional<Message> findByIdAndChatId(
            Long id,
            Long chatId
    );
}