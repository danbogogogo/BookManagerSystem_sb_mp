package com.spring.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.spring.pojo.User;

public interface UserService extends IService<User> {
  boolean addUser(User user);
    boolean removeUser(String id);
    boolean updateUser(User user);
    User selectUser(String id);
}
