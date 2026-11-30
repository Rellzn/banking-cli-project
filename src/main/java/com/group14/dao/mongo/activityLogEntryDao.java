package com.group14.dao.mongo;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.bson.types.ObjectId;

import com.group14.model.mongo.activityLogEntry;
import com.group14.model.mongo.logCategory;

/*
    Log is append-only. 
    Time ranges should be written to INCLUDE start point and EXCLUDE end point
    List results should be newest first and never null.
 */
public interface activityLogEntryDao {
    //create
    activityLogEntry insert(Long employeeId, logCategory category);

    //read
    Optional<activityLogEntry> findById(ObjectId id);
    List<activityLogEntry> findByEmployeeId(Long employeeId, int limit);
    List<activityLogEntry> findByCategory(logCategory category, int limit);
    List<activityLogEntry> findByTimeRange(Instant startTime, Instant endTime, int limit);
    List<activityLogEntry> findByTimeRangeAndEmployee(Long employeeId, Instant startTime, Instant endTime, int limit); 
    
    /*
        I am specifically NOT including update or delete functions in this entry.
        Letting users modify the activity log defeats the purpose of an activity log
        If we let a hypothetically guilty employee have the keys to the evidence locker,
        it will not be a very useful evidence locker. 
        Perhaps skipping the delete functions as well is a bit much, but I think it is correct.
    */
}
