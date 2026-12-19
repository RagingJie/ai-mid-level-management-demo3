package com.example.aimiddle.rag;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;

/**
 * RAG 知识库的数据访问层，使用 Spring {@link JdbcTemplate} 操作 {@code documents}（文档元数据）
 * 和 {@code doc_chunks}（文档切片及向量 JSON）两张表。
 * 这里只负责 SQL 的参数绑定、结果映射和批量写入；校验、向量计算及事务边界由服务层负责。
 */
@Repository
public class RagRepository {

    /** 将 documents 表的一行结果按列名映射为 {@link DocumentInfo}，时间戳转换为本地日期时间。 */
    private static final RowMapper<DocumentInfo> DOCUMENT_MAPPER = (rs, rowNum) -> new DocumentInfo(
            rs.getString("id"),
            rs.getString("filename"),
            rs.getLong("size_bytes"),
            rs.getInt("chunk_count"),
            rs.getTimestamp("created_at").toLocalDateTime());

    /** Spring 注入的 JDBC 模板，封装连接获取、预编译参数绑定和查询结果处理。 */
    private final JdbcTemplate jdbcTemplate;

    /**
     * 通过构造器注入 JDBC 模板。
     *
     * @param jdbcTemplate 用于访问 RAG 相关数据表的 Spring JDBC 模板
     */
    public RagRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * 向 documents 表插入一份文档的元数据。
     *
     * @param document 新文档的元数据，其标识、文件名、字节数、切片数和创建时间会分别写入对应列
     */
    public void insertDocument(DocumentInfo document) {
        jdbcTemplate.update("""
                        INSERT INTO documents (id, filename, size_bytes, chunk_count, created_at)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                document.documentId(), document.filename(), document.sizeBytes(),
                document.chunkCount(), document.createdAt());
    }

    /**
     * 批量插入一份文档的全部切片及其向量，切片顺序编号从 0 开始。
     * 正文和向量 JSON 按下标一一对应；遍历以正文列表长度为界，向量列表不能比它短（通常二者等长）。
     * 通常由同一个上层事务与 {@link #insertDocument(DocumentInfo)} 一起调用。
     *
     * @param documentId 切片所属文档的唯一标识
     * @param chunkContents 按文档顺序排列的切片正文列表
     * @param embeddingJsonList 与正文列表同下标对应的向量 JSON 字符串列表，长度不能小于正文列表
     * @throws IndexOutOfBoundsException 向量 JSON 列表比正文列表短，导致某个下标取不到对应向量
     */
    public void insertChunks(String documentId, List<String> chunkContents, List<String> embeddingJsonList) {
        String sql = "INSERT INTO doc_chunks (document_id, chunk_index, content, embedding) VALUES (?, ?, ?, ?)"; // 每片一行：所属文档、顺序号、正文、向量 JSON
        List<Object[]> batchArgs = new ArrayList<>(); // 收集 JDBC 批量更新的参数数组，每个数组对应一条切片
        for (int i = 0; i < chunkContents.size(); i++) {
            batchArgs.add(new Object[]{documentId, i, chunkContents.get(i), embeddingJsonList.get(i)}); // 列表下标同时作为 chunk_index，保证正文和向量对齐
        }
        jdbcTemplate.batchUpdate(sql, batchArgs);
    }

    /**
     * 查询全部文档元数据，按创建时间从新到旧排列；时间相同时按文档 id 倒序，保证顺序稳定。
     *
     * @return 文档元数据列表，没有文档时为空列表
     */
    public List<DocumentInfo> listDocuments() {
        return jdbcTemplate.query("""
                        SELECT id, filename, size_bytes, chunk_count, created_at
                        FROM documents
                        ORDER BY created_at DESC, id DESC
                        """,
                DOCUMENT_MAPPER);
    }

    /**
     * 显式先删除该文档的全部切片，再删除文档记录，避免依赖不同数据库对级联行为的差异。
     * 删除切片后，以 documents 表实际删除的行数判断文档是否存在并删除成功；
     * 即使文档记录已不存在，前面的切片清理语句仍会执行。
     *
     * @param documentId 要删除的文档唯一标识
     * @return documents 表实际删除的行数大于 0 时返回 true，否则返回 false
     */
    public boolean deleteDocument(String documentId) {
        jdbcTemplate.update("DELETE FROM doc_chunks WHERE document_id = ?", documentId);
        return jdbcTemplate.update("DELETE FROM documents WHERE id = ?", documentId) > 0;
    }

    /**
     * 全量读取所有切片，并联表带出所属文档的文件名，供内存余弦相似度检索使用。
     * 结果按切片表自增主键 {@code c.id} 排序，即基本保持插入顺序；内连接只返回仍有关联文档的切片。
     *
     * @return 包含标识、文件名、顺序号、正文和向量 JSON 的切片列表，没有数据时为空列表
     */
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
