package com.group14.service;

import java.util.Optional;

import org.mindrot.jbcrypt.BCrypt;

import com.group14.dao.banking.EmployeeDao;
import com.group14.dao.banking.UserDao;
import com.group14.exception.AuthenticationException;
import com.group14.exception.DuplicateRecordException;
import com.group14.model.Employee;
import com.group14.model.User;
import static com.group14.service.Validators.isBlank;
import static com.group14.service.Validators.optionalText;
import static com.group14.service.Validators.passwordMatches;
import static com.group14.service.Validators.requirePassword;
import static com.group14.service.Validators.requireText;
;

public class AuthService {

    private static final String BAD_LOGIN = "Invalid username or password";
    private final UserDao users;
    private final EmployeeDao employees;
    
    public AuthService(UserDao users, EmployeeDao employees){
        this.users = users;
        this.employees = employees;
    }

    public User register(String firstName, String lastName, String userName, String password) {
        firstName = requireText(firstName, "First name");
        userName = requireText(userName, "Username");
        lastName = optionalText(lastName, "Last name");
        requirePassword(password);
        if (users.findByUserName(userName).isPresent()){
            throw new DuplicateRecordException("Username already taken");
        }

        String hash = BCrypt.hashpw(password, BCrypt.gensalt());
        
        
        return users.insert(new User(firstName, lastName, userName, hash));
    }

    public Session login(String userName, String password) {
        if (isBlank(userName) || isBlank(password)) {
            throw new AuthenticationException(BAD_LOGIN);
        }

        Optional<User> found = users.findByUserName(userName.trim());
        if (found.isEmpty()) {
            throw new AuthenticationException(BAD_LOGIN);
        }

        User user = found.get();
        if (!passwordMatches(password, user.getPasswordHash())) {
            throw new AuthenticationException(BAD_LOGIN);
        }

        return Session.of(user);
    }

    public Session loginEmployee(String userName, String password) {
        if (isBlank(userName) || isBlank(password)) {
            throw new AuthenticationException(BAD_LOGIN);
        }

        Optional<Employee> found = employees.findByUserName(userName.trim());
        if (found.isEmpty()) {
            throw new AuthenticationException(BAD_LOGIN);
        }

        Employee employee = found.get();
        if (!passwordMatches(password, employee.getPasswordHash())) {
            throw new AuthenticationException(BAD_LOGIN);
        }

        return Session.of(employee);
    }

    
    
    /* ================================================== Deprecated
     *                                                                  UserDataServices uses the same validation for updating
     *                                                                  user records, changing passwords, etc.
     *                                                                  figured it would be cleaner to move to separate util class
     */

    //moved to Validators as requireText()
    // private static String requireFirstName(String firstName) {
    //     if (firstName == null || firstName.isBlank()) {        
    //         throw new ValidationException("First name is required");
    //     }
    //     String trimmed = firstName.trim();  
    //     if (trimmed.length() > 60) {   
    //         throw new ValidationException("First name must be at most 60 characters");
    //     }
    //     return trimmed;
    // }

    // //moved to Validators
    // private static boolean passwordMatches(String password, String storedHash) {
    //     if (storedHash == null) {
    //         return false;
    //     }
    //     try {
    //         return BCrypt.checkpw(password, storedHash);
    //     } catch (IllegalArgumentException notABcryptHash) {
    //         // e.g. a test user inserted by hand with a plain-text password
    //         return false;
    //     }
    // }

    // //moved to Validators as requireText()
    // private static String requireUserName(String userName) {
    //     if (userName == null || userName.isBlank()){
    //         throw new ValidationException("Username is required");
    //     }
    //     String trimmed = userName.trim();

    //     if (trimmed.length() > 60) {
    //         throw new ValidationException("Username must be at most 60 characters");
    //     }
    //     return trimmed;
    // }

    // //moved to Validators
    // private static void requirePassword(String password){
    //     if (password == null || password.isBlank()){
    //         throw new ValidationException("Password is required");
    //     }
    //     if (password.length() < 8) {
    //         throw new ValidationException("Password must be at least 8 characters");
    //     }
    // }

    // //moved to Validators as optionalText()
    // private static String optionalLastNameCleaner(String lastName){
    //     if (lastName == null || lastName.isBlank()) {        
    //         return null;
    //     }
    //     String trimmed = lastName.trim();  
    //     if (trimmed.length() > 60) {   
    //         throw new ValidationException("Last name must be at most 60 characters");
    //     }
    //     return trimmed;
    // }

    
}
