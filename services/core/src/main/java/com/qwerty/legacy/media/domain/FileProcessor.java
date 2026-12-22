package com.qwerty.legacy.media.domain;


public interface FileProcessor {
    PreparedFile prepare(byte[] data);
}
