package com.spring.pojo;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

@Schema(description = "用户实体")
@Data
@TableName("user")
public class User {

    @Schema(description = "用户ID", example = "1001")
    @TableId(type = IdType.ASSIGN_ID)
    private String userId;

    @Schema(description = "用户姓名", example = "张三")
    @NotBlank(message = "用户姓名不能为空")
    @Size(min = 1, max = 50, message = "用户姓名长度必须在1到50之间")
    private String userName;

    @Schema(description = "手机号", example = "13800138000")
    @NotBlank(message = "联系方式不能为空")
    @Pattern(regexp = "^\\d{11}$", message = "电话号码必须是11位数字")
    private String phoneNum;

    @Schema(description = "年龄", example = "23")
    @Min(value = 1, message = "年龄不能小于1")
    @Max(value = 100, message = "年龄不能大于100")
    private Integer age;

    @Schema(description = "当前借阅数量", example = "2")
    @Min(value = 0, message = "借阅数量不能是负数")
    private Integer borrowNum;


    private String role;
    /**
     * 密码：前端能传进来（注册/改密码），但查询用户时不会返回给前端。
     * 现在暂时存明文，等熟悉了整个流程再换成 BCrypt 加密。
     */
    @Schema(description = "密码（仅注册/改密码时传入，查询不返回）", example = "abc12345")
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Size(min = 6, max = 32, message = "密码长度必须在6到32位之间")
    private String password;



}
