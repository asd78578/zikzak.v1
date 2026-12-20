package com.example.zikzak.messageservice;

import com.example.zikzak.messageservice.chat.ChatMembershipClient;
import com.example.zikzak.messageservice.message.Message;
import com.example.zikzak.messageservice.message.MessageRepository;
import com.example.zikzak.messageservice.message.MessageService;
import com.example.zikzak.messageservice.message.dto.MessageCursorPage;
import jakarta.persistence.EntityManager;
import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
        + "com.example.zikzak.messageservice.MessageHistorySqlIntegrationTest$SqlProbe")
@Transactional
public class MessageHistorySqlIntegrationTest extends PostgresContainerTest {
    private static final long CHAT = 44001L;

    @Autowired private MessageRepository repository;
    @Autowired private MessageService service;
    @Autowired private EntityManager entityManager;
    @MockBean private ChatMembershipClient membership;

    @Test
    void historyQueryCountDoesNotGrowWithPageSize() {
        // Both 50-row pages must be full, with one more row after them.
        repository.saveAllAndFlush(IntStream.rangeClosed(1, 101)
                .mapToObj(i -> new Message(
                        CHAT,
                        25L,
                        "Day44 history " + i
                ))
                .toList());

        for (int size : List.of(10, 50)) {
            var first = measure(size, null);
            var next = measure(size, first.nextBeforeId());
            var firstIds = first.content().stream().map(m -> m.id()).toList();
            assertThat(next.content().stream().map(m -> m.id()).toList())
                    .doesNotContainAnyElementsOf(firstIds);
        }
    }

    private MessageCursorPage measure(int size, Long beforeId) {
        entityManager.clear();
        List<String> sql = new ArrayList<>();
        MessageCursorPage page;
        SqlProbe.active.set(sql);
        try {
            page = service.historyBefore(CHAT, "Bearer test", beforeId, size);
        } finally {
            SqlProbe.active.remove();
        }

        long reads = sql.stream().filter(s -> SqlProbe.MESSAGES.matcher(s).find()).count();
        int expected = beforeId == null ? 1 : 2;
        String label = "size=" + size + " page=" + (beforeId == null ? "first" : "next");
        System.out.printf("DAY44 %s rows=%d messagesSQL=%d totalSQL=%d%n",
                label, page.content().size(), reads, sql.size());
        assertThat(reads).as("%s SQL %s", label, sql).isEqualTo(expected);
        assertThat(sql).as("%s unexpected additional SQL", label).hasSize(expected);
        assertThat(page.content()).hasSize(size);
        assertThat(page.hasMore()).isTrue();
        assertThat(page.nextBeforeId()).isNotNull().isEqualTo(page.content().getLast().id());
        return page;
    }

    // Only the synchronous test thread records statements during historyBefore().
    public static final class SqlProbe implements StatementInspector {
        private static final ThreadLocal<List<String>> active = new ThreadLocal<>();
        private static final Pattern MESSAGES = Pattern.compile(
                "(?is)\\bselect\\b.*?\\bfrom\\s+(?:[\\w\"]+\\.)?\"?messages\\b");

        @Override
        public String inspect(String sql) {
            List<String> statements = active.get();
            if (statements != null) {
                statements.add(sql);
            }
            return sql;
        }
    }
}
