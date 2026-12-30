package com.spring.dto;

import com.spring.pojo.Book;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 提供给 Agent 精排的精简图书候选对象。
 * 刻意去掉 userId（借阅人隐私），只保留推荐所需的公开信息。
 */
@Data
@Schema(description = "Agent 粗召回候选图书")
public class BookCandidateDTO {

    @Schema(description = "图书ID")
    private String id;

    @Schema(description = "书名")
    private String name;

    @Schema(description = "作者")
    private String author;

    @Schema(description = "分类")
    private String variety;

    @Schema(description = "是否已被借出（false=在馆可借，true=已借出）")
    private boolean borrowed;

    @Schema(description = "标签")
    private String tags;

    @Schema(description = "图书简介")
    private String description;

    public static BookCandidateDTO from(Book book) {
        BookCandidateDTO dto = new BookCandidateDTO();
        dto.setId(book.getId());
        dto.setName(book.getName());
        dto.setAuthor(book.getAuthor());
        dto.setVariety(book.getVariety());
        dto.setBorrowed(book.isBorrowed());
        dto.setTags(book.getTags());
        dto.setDescription(book.getDescription());
        return dto;
    }
}
