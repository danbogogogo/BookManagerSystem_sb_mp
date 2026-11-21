package com.spring.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.spring.pojo.User;

import java.util.List;

public interface UserService extends IService<User> {
  boolean addUser(User user);
    boolean removeUser(String id);
    boolean updateUser(User user);
    User selectUser(String id);
    List<User> queryByPage(int pageSize,int currentPage,Integer age);
    void login(String userId,String password);
}
