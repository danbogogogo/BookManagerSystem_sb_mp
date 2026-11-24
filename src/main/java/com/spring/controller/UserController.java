package com.spring.controller;

import cn.dev33.satoken.annotation.SaCheckRole;
import cn.dev33.satoken.stp.StpUtil;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.spring.Service.UserService;
import com.spring.mapper.UserMapper;
import com.spring.pojo.User;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
//con就是接受请求,执行service方法,返回响应(有必要的时候要校验)
@Tag(name = "用户管理")
@Validated
@RestController
@RequestMapping("/user")
public class UserController {
//@valid之对于对象的字段起作用
    @Autowired
    private UserService userService;
    private boolean canOperate(String userId){
        return StpUtil.hasRole("admin")||StpUtil.getLoginIdAsString().equals(userId);
    }

    @SaCheckRole("admin")
   @Operation(summary = "新增用户")
   @PostMapping
   public Result<String> addUser(@RequestBody @Valid User user){
       userService.addUser(user);
            return Result.ok();



   }

   @Operation(summary = "删除用户")
   @DeleteMapping
    public Result removeUser(@RequestParam  @NotBlank String id){
       if(!canOperate(id)){
           throw new BusinessException("不要操作其他人数据,你没有该权限");
       }
       userService.removeUser(id);   // service 不存在会抛异常，失败走异常通道
       return Result.ok();
   }


   @Operation(summary = "修改用户")
   @PutMapping
    public Result updateUser(@RequestBody @Valid User user){
       if(!canOperate(user.getUserId())){
           throw new BusinessException("不要操作其他人数据,你没有该权限");
       }
       userService.updateUser(user);   // 同上
       return Result.ok();
   }

    @SaCheckRole("admin")
   @Operation(summary = "根据ID查询用户")
   @GetMapping("/{id}")
   public Result<User> selectUser(@PathVariable @NotBlank String id){
       return Result.ok(userService.selectUser(id));   // selectUser 内部不存在会抛异常
   }
    @SaCheckRole("admin")
    @Operation(summary = "查询用户列表")
    @GetMapping("/list")   // BookController 和 UserController 各加一个
    public Result<List<User>> list() {
        return Result.ok(userService.list());
    }


    @SaCheckRole("admin")
  @GetMapping("/page")
  //要直接访问哪个对象-再url里面填入数据
  //要传值
  public
  Result<List <com.spring.pojo.User>> queryByPage(@RequestParam(defaultValue ="1") int pageSize,
                                                  @RequestParam(defaultValue ="1") int currentPage,
                                                  @RequestParam Integer age){

      return Result.ok(userService.queryByPage(pageSize,currentPage,age));
  }




}
