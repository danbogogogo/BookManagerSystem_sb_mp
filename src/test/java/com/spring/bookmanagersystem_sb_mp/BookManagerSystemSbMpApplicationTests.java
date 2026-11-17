package com.spring.bookmanagersystem_sb_mp;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.spring.Service.BookService;
import com.spring.Service.UserService;
import com.spring.mapper.UserMapper;
import com.spring.pojo.User;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
class BookManagerSystemSbMpApplicationTests {
    //自动装配要是没有装上看是不是扫包没上去
    @Autowired
    private UserService userService;
    @Autowired
    private UserMapper userMapper;
    @Test
    void contextLoads() {
        User u=new User();
        u.setUserName("admin");
        u.setBorrowNum(1);
        u.setPhoneNum("18888888888");
        u.setUserId("123");
        System.out.println(userService.addUser(u));
        System.out.println(userService.removeUser("123"));
        System.out.println(userService.removeUser("123"));
    }

    @Test
    void ttt(){
        IPage<User> page=new Page<>(2,3);
        LambdaQueryWrapper<User> lqw=new LambdaQueryWrapper();
        lqw.gt(User::getAge,12);
        userMapper.selectPage(page,lqw);
        System.out.println(page.getRecords());

    }

}
