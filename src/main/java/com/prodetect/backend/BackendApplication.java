package com.prodetect.backend;

import com.prodetect.operator.SuperAdminInvitationCommand;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.util.Arrays;

@SpringBootApplication
public class BackendApplication {

	public static void main(String[] args) {
		if (Arrays.asList(args).contains("--reissue-super-admin-invitation")) {
			if (args.length != 1) {
				throw new IllegalArgumentException("The reissue command does not accept additional arguments.");
			}
			SuperAdminInvitationCommand.run();
			return;
		}
		SpringApplication.run(BackendApplication.class, args);
	}

}
