package com.spring.controller;

import cn.dev33.satoken.stp.StpUtil;
import com.spring.Service.UserService;
import com.spring.pojo.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 登录 / 退出 / 当前用户。
 *
 * 统一用 Result 返回，前端只需要一套解析逻辑；
 * 登录成功把 token 放在 data 里返回，前端存 localStorage，后续请求带 header "satoken"。
 */
@Tag(name = "登录认证")
@RestController
public class RegisterController {

    @Autowired
    private UserService userService;
//这里是没有像实体类里面那样加上注解实现框架自动帮忙校验什么的,所以要手动写上校验
    @Operation(summary = "用户登录，成功返回 token（后续请求放到 satoken 请求头里）")
    @PostMapping("/doLogin")
    public Result<String> doLogin(@RequestParam String userId, @RequestParam String password) {
        User user = userService.getById(userId);
        // 用户不存在和密码错误返回同一句提示，避免被用来探测账号是否存在
        if (user == null || user.getPassword() == null || !user.getPassword().equals(password)) {
            throw new BusinessException("账号或密码错误");
        }
        StpUtil.login(userId);
        return Result.ok(StpUtil.getTokenValue());
    }

    @Operation(summary = "退出登录")
    @PostMapping("/logout")
    public Result<?> logout() {
        StpUtil.logout();
        return Result.ok();
    }

    @Operation(summary = "当前登录用户信息")
    @GetMapping("/myInfo")
    public Result<User> myInfo() {
        String userId = StpUtil.getLoginIdAsString();
        return Result.ok(userService.selectUser(userId));
    }
}
