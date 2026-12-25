package com.dcp.api_service.v1.users.entities;

import lombok.Data;

import java.io.Serializable;

// The table's primary key is the pair, with no id column of its own
@Data
public class UserStudyPlanId implements Serializable {
	private Long user;
	private Long studyPlanId;
}
