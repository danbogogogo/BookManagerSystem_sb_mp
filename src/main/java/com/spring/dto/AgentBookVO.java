package com.spring.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 推送给前端的推荐图书卡片（对应 SSE 的 books 事件）。
 * 书名、作者、分类、是否在馆全部取自数据库真实记录，仅 reason 来自模型。
 */
@Data
@Schema(description = "Agent 推荐图书卡片")
public class AgentBookVO {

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

    @Schema(description = "AI 推荐理由（基于馆藏信息生成）")
    private String reason;

    public static AgentBookVO from(BookCandidateDTO candidate, String reason) {
        AgentBookVO vo = new AgentBookVO();
        vo.setId(candidate.getId());
        vo.setName(candidate.getName());
        vo.setAuthor(candidate.getAuthor());
        vo.setVariety(candidate.getVariety());
        vo.setBorrowed(candidate.isBorrowed());
        vo.setTags(candidate.getTags());
        vo.setReason(reason);
        return vo;
    }
}
