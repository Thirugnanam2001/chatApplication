package com.chatApplication.repository;

import com.chatApplication.model.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    User findByUsername(String username);

    List<User> findByActiveTrue();

    List<User> findByJoinedAtAfter(LocalDateTime dateTime);

    @Modifying
    @Transactional
    @Query("UPDATE User u SET u.active = false WHERE u.username = :username")
    void deactivateUser(@Param("username") String username);

    @Modifying
    @Transactional
    @Query("UPDATE User u SET u.active = true WHERE u.username = :username")
    void activateUser(@Param("username") String username);

    @Query("SELECT COUNT(u) FROM User u WHERE u.active = true")
    long countActiveUsers();

    @Query("SELECT u.username FROM User u WHERE u.active = true")
    List<String> findAllActiveUsernames();

    boolean existsByUsername(String username);

    @Modifying
    @Transactional
    @Query("DELETE FROM User u WHERE u.active = false AND u.joinedAt < :cutoffDate")
    int deleteInactiveUsersSince(@Param("cutoffDate") LocalDateTime cutoffDate);
}