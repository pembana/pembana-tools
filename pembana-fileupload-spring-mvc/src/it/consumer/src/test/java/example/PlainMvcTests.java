/*
 * Copyright 2026 Pembana Tools contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package example;

import java.nio.file.Path;

import org.apache.catalina.startup.Tomcat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Run a dispatcher and servlet container without Spring Boot.
 *
 * @author Gunnar Hillert
 * @since 1.0
 */
class PlainMvcTests {

	@Test
	void servletUploads(@TempDir Path directory) throws Exception {
		Tomcat server = new Tomcat();
		server.setBaseDir(directory.toString());
		server.setPort(0);
		server.getConnector().setProperty("address", "127.0.0.1");
		var context = server.addContext("", directory.toString());
		var spring = new AnnotationConfigWebApplicationContext();
		spring.register(MvcConfiguration.class, UploadScenario.class);
		var dispatcher = Tomcat.addServlet(context, "mvc", new DispatcherServlet(spring));
		dispatcher.setLoadOnStartup(1);
		dispatcher.setAsyncSupported(true);
		context.addServletMappingDecoded("/", "mvc");
		try {
			server.start();
			UploadScenario.exercise(spring, server.getConnector().getLocalPort());
		}
		finally {
			server.stop();
			server.destroy();
		}
	}

	@Configuration(proxyBeanMethods = false)
	@EnableWebMvc
	static class MvcConfiguration {

	}

}
