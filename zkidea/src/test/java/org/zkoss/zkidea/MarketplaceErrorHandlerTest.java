package org.zkoss.zkidea;

import com.intellij.diagnostic.JetBrainsMarketplaceErrorReportSubmitter;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.diagnostic.ErrorReportSubmitter;
import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Exceptions attributed to this plugin reach its JetBrains Marketplace page only when
 * {@code plugin.xml} registers the platform's Marketplace error handler (issue #76).
 */
public class MarketplaceErrorHandlerTest extends BasePlatformTestCase {

    private static final String PLUGIN_ID = "org.zkoss.zkidea";
    private static final ExtensionPointName<ErrorReportSubmitter> ERROR_HANDLER_EP =
            ExtensionPointName.create("com.intellij.errorHandler");

    public void testPluginRegistersMarketplaceErrorHandler() {
        // Without the descriptor, a missing handler would be a false red.
        assertNotNull(PLUGIN_ID + " descriptor is not loaded in the test fixture",
                PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID)));

        List<ErrorReportSubmitter> marketplaceHandlers = ERROR_HANDLER_EP.getExtensionList()
                .stream()
                .filter(handler -> handler instanceof JetBrainsMarketplaceErrorReportSubmitter)
                .filter(MarketplaceErrorHandlerTest::isRegisteredByThisPlugin)
                .collect(Collectors.toList());

        assertEquals("Marketplace error handlers registered by " + PLUGIN_ID,
                1, marketplaceHandlers.size());
    }

    private static boolean isRegisteredByThisPlugin(ErrorReportSubmitter handler) {
        return PLUGIN_ID.equals(handler.getPluginDescriptor().getPluginId().getIdString());
    }
}
