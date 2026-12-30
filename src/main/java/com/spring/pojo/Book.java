package com.spring.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Schema(description = "图书实体")
@Data
@TableName("book")
//以后防御性校验不用自己写(数据来自json的不用,但是如果从网址上面拿到的要自己写)
public class Book {
    @Schema(description = "图书ID", example = "1943021782543826945")
    @TableId(type = IdType.ASSIGN_ID)
    private String id;

    @Schema(description = "书名", example = "Java核心技术卷I")
    @NotBlank(message = "图书名称不能为空")
    @Size(max = 50, message = "图书名称长度不能超过50")
    private String name;

    @Schema(description = "作者", example = "霍斯特曼")
    @NotBlank(message = "作者名称不能为空")
    private String author;

    @Schema(description = "分类", example = "计算机")
    @NotBlank(message = "作者不能为空")
    private String variety;

    @Schema(description = "是否已被借出", example = "false")
    private boolean borrowed=false;

    @Schema(description = "当前借阅人ID，null表示在馆可借", example = "1001", nullable = true)
    private String userId;

    @Schema(description = "标签，逗号分隔，供 Agent 粗召回与精排使用", example = "高数,复习,习题", nullable = true)
    @Size(max = 200, message = "标签长度不能超过200")
    private String tags;

    @Schema(description = "图书简介，供 Agent 理解定位与推荐理由", example = "适合基础一般、冲刺期末高分的学生刷题巩固", nullable = true)
    @Size(max = 500, message = "图书简介长度不能超过500")
    private String description;









}
