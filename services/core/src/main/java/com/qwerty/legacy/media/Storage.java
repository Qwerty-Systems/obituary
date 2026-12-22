package com.qwerty.legacy.media;

import org.springframework.core.io.Resource;

public interface Storage {
    void put(String key, byte[] data, String contentType);

    Resource load(String key);

    void delete(String key);
}
