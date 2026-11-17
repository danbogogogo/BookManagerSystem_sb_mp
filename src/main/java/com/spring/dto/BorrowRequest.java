package com.spring.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Schema(description = "借阅请求参数")
@Data
public class BorrowRequest {

    @Schema(description = "用户ID", example = "1001")
    @NotBlank(message = "用户id不能为空")
    private String userId;

    @Schema(description = "图书ID", example = "1943021782543826945")
    @NotBlank(message = "图书id不能为空")
    private String bookId;
}
