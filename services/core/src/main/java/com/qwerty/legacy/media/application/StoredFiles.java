package com.qwerty.legacy.media.application;

import com.qwerty.legacy.storage.Storage;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Removes files only once the database change that orphans them has committed. */
@Component
class StoredFiles {
    private final Storage storage;

    StoredFiles(Storage storage) {
        this.storage = storage;
    }

    void deleteAfterCommit(List<String> keys) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                keys.forEach(storage::delete);
            }
        });
    }
}
