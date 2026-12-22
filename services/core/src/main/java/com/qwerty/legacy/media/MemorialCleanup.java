package com.qwerty.legacy.media;

import com.qwerty.legacy.memorial.domain.MemorialDeleting;
import com.qwerty.legacy.storage.Storage;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Removes a memorial's files, but only once its deletion has committed. */
@Component
class MemorialCleanup {
    private final JdbcClient db;
    private final Storage storage;

    MemorialCleanup(JdbcClient db, Storage storage) {
        this.db = db;
        this.storage = storage;
    }

    @EventListener
    void on(MemorialDeleting event) {
        List<String> keys = db.sql("select storage_key from media where memorial_id=?")
                .param(event.memorialId()).query(String.class).list();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                keys.forEach(storage::delete);
            }
        });
    }
}
