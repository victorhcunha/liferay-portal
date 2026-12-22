/**
 * SPDX-FileCopyrightText: (c) 2026 Liferay, Inc. https://liferay.com
 * SPDX-License-Identifier: LGPL-2.1-or-later OR LicenseRef-Liferay-DXP-EULA-2.0.0-2023-06
 */

package com.liferay.portal.search.elasticsearch8.internal.sidecar;

import com.liferay.portal.kernel.dependency.manager.DependencyManagerSyncUtil;
import com.liferay.portal.kernel.util.HashMapBuilder;
import com.liferay.portal.kernel.util.MapUtil;
import com.liferay.portal.search.elasticsearch8.internal.connection.ElasticsearchConnectionFixture;
import com.liferay.portal.search.test.util.IdempotentRetryAssert;
import com.liferay.portal.test.rule.LiferayUnitTestRule;

import java.nio.file.Files;
import java.nio.file.Path;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

import org.junit.Assert;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;

import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

/**
 * @author Selena Aungst
 */
public class SidecarTest {

	@ClassRule
	@Rule
	public static final LiferayUnitTestRule liferayUnitTestRule =
		LiferayUnitTestRule.INSTANCE;

	@Test
	public void testStart() throws Exception {
		ElasticsearchConnectionFixture elasticsearchConnectionFixture =
			_createElasticsearchConnectionFixture(null);

		String sidecarJVMOptions = MapUtil.getString(
			elasticsearchConnectionFixture.
				getElasticsearchConfigurationProperties(),
			"sidecarJVMOptions");

		_testStart(sidecarJVMOptions + "|-XX:-UseCompressedOops");
		_testStart(sidecarJVMOptions);
	}

	@Test
	public void testStopBeforePortalIsStarted() throws Exception {
		_deleteSharedArchive();

		ElasticsearchConnectionFixture elasticsearchConnectionFixture =
			_createElasticsearchConnectionFixture(null);

		Callable<?> syncCallable = null;

		try {
			syncCallable = _createNode(elasticsearchConnectionFixture);
		}
		finally {
			elasticsearchConnectionFixture.destroyNode();
		}

		syncCallable.call();

		_assertSharedArchiveDumpIsNotStarted();
	}

	private void _assertSharedArchiveDumpIsNotStarted() {
		Assert.assertFalse(Files.exists(_dumpClassListPath));
		Assert.assertFalse(Files.exists(_sharedArchiveFingerprintPath));
		Assert.assertFalse(Files.exists(_sharedArchivePath));
	}

	private ElasticsearchConnectionFixture
		_createElasticsearchConnectionFixture(String sidecarJVMOptions) {

		ElasticsearchConnectionFixture.Builder builder =
			ElasticsearchConnectionFixture.builder();

		builder.clusterName(SidecarTest.class.getSimpleName());

		if (sidecarJVMOptions != null) {
			builder.elasticsearchConfigurationProperties(
				HashMapBuilder.<String, Object>put(
					"sidecarJVMOptions", sidecarJVMOptions
				).build());
		}

		return builder.build();
	}

	private Callable<?> _createNode(
		ElasticsearchConnectionFixture elasticsearchConnectionFixture) {

		try (MockedStatic<DependencyManagerSyncUtil>
				dependencyManagerSyncUtilMockedStatic = Mockito.mockStatic(
					DependencyManagerSyncUtil.class)) {

			elasticsearchConnectionFixture.createNode();

			ArgumentCaptor<Callable<?>> argumentCaptor =
				ArgumentCaptor.captor();

			dependencyManagerSyncUtilMockedStatic.verify(
				() -> DependencyManagerSyncUtil.registerSyncCallable(
					argumentCaptor.capture()));

			return argumentCaptor.getValue();
		}
	}

	private void _deleteSharedArchive() throws Exception {
		Files.deleteIfExists(_sharedArchiveFingerprintPath);
		Files.deleteIfExists(_sharedArchivePath);
	}

	private void _testStart(String sidecarJVMOptions) throws Exception {
		_deleteSharedArchive();

		ElasticsearchConnectionFixture elasticsearchConnectionFixture =
			_createElasticsearchConnectionFixture(sidecarJVMOptions);

		try {
			Callable<?> syncCallable = _createNode(
				elasticsearchConnectionFixture);

			_assertSharedArchiveDumpIsNotStarted();

			syncCallable.call();

			IdempotentRetryAssert.retryAssert(
				2, TimeUnit.MINUTES, 1, TimeUnit.SECONDS,
				() -> {
					Assert.assertTrue(
						Files.exists(_sharedArchiveFingerprintPath));

					return null;
				});
		}
		finally {
			elasticsearchConnectionFixture.destroyNode();
		}

		elasticsearchConnectionFixture = _createElasticsearchConnectionFixture(
			sidecarJVMOptions + "|-Xshare:on");

		try {
			elasticsearchConnectionFixture.createNode();
		}
		finally {
			elasticsearchConnectionFixture.destroyNode();
		}
	}

	private static final Path _dumpClassListPath = Path.of(
		"tmp/sidecar-elasticsearch/sidecar.classlist.tmp");
	private static final Path _sharedArchiveFingerprintPath = Path.of(
		"tmp/sidecar-elasticsearch/sidecar.jsa.fingerprint");
	private static final Path _sharedArchivePath = Path.of(
		"tmp/sidecar-elasticsearch/sidecar.jsa");

}