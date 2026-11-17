package com.spring.controller;

import com.spring.Service.UserService;
import com.spring.pojo.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "用户管理")
@Validated
@RestController
@RequestMapping("/user")
public class UserController {
//@valid之对于对象的字段起作用
    @Autowired
    private UserService userService;


   @Operation(summary = "新增用户")
   @PostMapping
   public Result<String> addUser(@RequestBody @Valid User user){
       userService.addUser(user);
            return Result.ok();



   }

   @Operation(summary = "删除用户")
   @DeleteMapping
    public Result removeUser(@RequestParam  @NotBlank String id){
       userService.removeUser(id);   // service 不存在会抛异常，失败走异常通道
       return Result.ok();
   }


   @Operation(summary = "修改用户")
   @PutMapping
    public Result updateUser(@RequestBody @Valid User user){
       userService.updateUser(user);   // 同上
       return Result.ok();
   }

   @Operation(summary = "根据ID查询用户")
   @GetMapping("/{id}")
   public Result<User> selectUser(@PathVariable @NotBlank String id){
       return Result.ok(userService.selectUser(id));   // selectUser 内部不存在会抛异常
   }
    @Operation(summary = "查询用户列表")
    @GetMapping("/list")   // BookController 和 UserController 各加一个
    public Result<List<User>> list() {
        return Result.ok(userService.list());
    }

   // @RequestMapping("/{pageSize}/{currentPage}")
 //  public Result




}
