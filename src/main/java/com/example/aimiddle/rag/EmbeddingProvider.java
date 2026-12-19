package com.example.aimiddle.rag;

public interface EmbeddingProvider {

    float[] embed(String text);

    String name();
}
