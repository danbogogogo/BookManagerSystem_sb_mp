package com.spring.Service;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.spring.controller.BusinessException;
import com.spring.mapper.UserMapper;
import com.spring.pojo.User;
import org.springframework.stereotype.Service;
//防御性校验
@Service
    public class UserServiceImpl extends ServiceImpl<UserMapper, User> implements UserService {




    @Override
    public boolean addUser(User user) {

            if(user.getUserId() == null){
                return this.save(user);
            }else{
                throw new BusinessException("该学生已存在");
            }



    }

    @Override
    public boolean removeUser(String id) {
        User user=this.getById(id);
        if(user == null){
            throw new BusinessException("该学生不存在");

        }else{
            this.removeById(id);
            return true;
        }

    }

        @Override
        public boolean updateUser(User user) {

            if(user == null){
                throw new BusinessException("该学生不存在");

            }else{
                this.updateById(user);
                return true;
            }


        }

    @Override
    public User selectUser(String id) {
        User user=this.getById(id);
        if(user == null){
            throw new BusinessException("该学生不存在");

        }
        return user;
    }
    // 自己的业务方法以后写在这里
}
