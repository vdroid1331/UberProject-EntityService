package com.example.uberprojectentityservice;

/** Where the files are. Another kind of storage only needs another implementation. */
interface DocumentStore {

    void put(String key, String contentType, byte[] content);

    byte[] get(String key);

    void delete(String key);
}
