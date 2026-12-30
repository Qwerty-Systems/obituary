package com.qwerty.legacy.storage;

import java.nio.file.Path;
import org.springframework.core.io.Resource;

public interface Storage {
    void put(String key, byte[] data, String contentType);

    void put(String key, Path file, String contentType);

    Resource load(String key);

    void delete(String key);
}
