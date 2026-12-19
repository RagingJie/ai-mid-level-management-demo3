package com.example.aimiddle.rag;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

@Repository
public class RagRepository {

    private static final RowMapper<DocumentInfo> DOCUMENT_MAPPER = (rs, rowNum) -> new DocumentInfo(
            rs.getString("id"),
            rs.getString("filename"),
            rs.getLong("size_bytes"),
            rs.getInt("chunk_count"),
            rs.getTimestamp("created_at").toLocalDateTime());

    private final JdbcTemplate jdbcTemplate;

    public RagRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void insertDocument(DocumentInfo document) {
        jdbcTemplate.update("""
                        INSERT INTO documents (id, filename, size_bytes, chunk_count, created_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                document.documentId(), document.filename(), document.sizeBytes(),
                document.chunkCount(), document.createdAt());
    }

    public void insertChunks(String documentId, List<String> chunkContents, List<String> embeddingJsonList) {
        String sql = "INSERT INTO doc_chunks (document_id, chunk_index, content, embedding) VALUES (?, ?, ?, ?)";
        List<Object[]> batchArgs = new ArrayList<>();
        for (int i = 0; i < chunkContents.size(); i++) {
            batchArgs.add(new Object[]{documentId, i, chunkContents.get(i), embeddingJsonList.get(i)});
        }
        jdbcTemplate.batchUpdate(sql, batchArgs);
    }

    public List<DocumentInfo> listDocuments() {
        return jdbcTemplate.query("""
                        SELECT id, filename, size_bytes, chunk_count, created_at
                        FROM documents
                        ORDER BY created_at DESC, id DESC
                        """,
                DOCUMENT_MAPPER);
    }

    /**
     * 显式先删切片再删文档，避免不同数据库对级联行为的差异。
     */
    public boolean deleteDocument(String documentId) {
        jdbcTemplate.update("DELETE FROM doc_chunks WHERE document_id = ?", documentId);
        return jdbcTemplate.update("DELETE FROM documents WHERE id = ?", documentId) > 0;
    }

    public List<ChunkRow> findAllChunks() {
        return jdbcTemplate.query("""
                        SELECT c.document_id, d.filename, c.chunk_index, c.content, c.embedding
                        FROM doc_chunks c
                        JOIN documents d ON d.id = c.document_id
                        ORDER BY c.id
                        """,
                (rs, rowNum) -> new ChunkRow(
                        rs.getString("document_id"),
                        rs.getString("filename"),
                        rs.getInt("chunk_index"),
                        rs.getString("content"),
                        rs.getString("embedding")));
    }
}
