package com.group14.dao.banking;

import java.util.List;
import java.util.Optional;

import com.group14.model.User;


public interface UserDao {

    User insert(User newUser);

    Optional<User> findByUserName(String userName);

    Optional<User> findById(Long userId);

    boolean updateProfile(Long userId, String firstName, String lastName, String userName);

    boolean updatePasswordHash(Long userId, String passwordHash);

    List<User> findByAccountId(Long accountId);
    
    List<User> search(String firstName, String lastName, String userName, int limit);

}
