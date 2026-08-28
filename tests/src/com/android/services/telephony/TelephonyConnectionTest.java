package com.android.services.telephony;

import static android.telecom.Connection.STATE_DISCONNECTED;
import static android.telephony.ims.ImsReasonInfo.CODE_LOCAL_CALL_CS_RETRY_REQUIRED;
import static android.telephony.ims.ImsReasonInfo.CODE_SIP_ALTERNATE_EMERGENCY_CALL;
import static android.telephony.ims.ImsReasonInfo.EXTRA_CODE_CALL_RETRY_EMERGENCY;

import static junit.framework.Assert.assertEquals;
import static junit.framework.Assert.assertNotNull;
import static junit.framework.Assert.assertNull;
import static junit.framework.Assert.assertTrue;
import static junit.framework.Assert.fail;
import static junit.framework.TestCase.assertFalse;

import static org.junit.Assert.assertNotEquals;
import static org.junit.Assume.assumeTrue;
import static org.junit.Assume.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.Rule;
import org.mockito.ArgumentCaptor;

import android.os.Bundle;
import android.os.PersistableBundle;
import android.platform.test.annotations.DisableFlags;
import android.platform.test.annotations.EnableFlags;
import android.platform.test.flag.junit.SetFlagsRule;
import android.telecom.Connection;
import android.telephony.CarrierConfigManager;
import android.telephony.ServiceState;
import android.telephony.DisconnectCause;
import android.telephony.emergency.EmergencyNumber;
import android.telephony.ims.ImsCallProfile;
import android.telephony.ims.ImsReasonInfo;

import androidx.test.runner.AndroidJUnit4;

import com.android.TelephonyTestBase;
import com.android.phone.Constants;
import com.android.internal.telephony.flags.Flags;
import com.android.internal.telephony.Call;
import com.android.internal.telephony.PhoneConstants;
import com.android.internal.telephony.d2d.DtmfTransport;
import com.android.internal.telephony.d2d.RtpTransport;
import com.android.internal.telephony.gsm.SuppServiceNotification;
import com.android.internal.telephony.imsphone.ImsPhoneConnection;
import com.android.phone.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mock;

import java.util.ArrayList;

@RunWith(AndroidJUnit4.class)
public class TelephonyConnectionTest extends TelephonyTestBase {
    @Rule
    public final SetFlagsRule mSetFlagsRule = new SetFlagsRule();

    @Mock
    private ImsPhoneConnection mImsPhoneConnection;
    @Mock
    private TelephonyConnectionService mTelephonyConnectionService;


    @Before
    public void setUp() throws Exception {
        super.setUp();

        when(mImsPhoneConnection.getState()).thenReturn(Call.State.ACTIVE);
        when(mImsPhoneConnection.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_IMS);
    }

    /**
     * Ensures an Ims connection uses the D2D communicator when it is enabled.
     */
    @Test
    public void testSetupCommunicator() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        // Enable D2D comms.
        when(c.mMockResources.getBoolean(eq(
                R.bool.config_use_device_to_device_communication))).thenReturn(true);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORTS_DEVICE_TO_DEVICE_COMMUNICATION_USING_DTMF_BOOL,
                true);

        c.setOriginalConnection(mImsPhoneConnection);
        assertNotNull(c.getCommunicator());
    }

    /**
     * Ensures an Ims connection does not use the D2D communicator when it is disabled.
     */
    @Test
    public void testDoNotSetupCommunicatorWhenDisabled() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        // Disable D2D comms.
        when(c.mMockResources.getBoolean(eq(
                R.bool.config_use_device_to_device_communication))).thenReturn(false);

        c.setOriginalConnection(mImsPhoneConnection);
        assertNull(c.getCommunicator());
    }

    /**
     * Ensures an Ims connection does not use the D2D communicator for a non-IMS call.
     */
    @Test
    public void testDoNotSetupCommunicatorForNonIms() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(false);
        // Disable D2D comms.
        when(c.mMockResources.getBoolean(eq(
                R.bool.config_use_device_to_device_communication))).thenReturn(true);

        c.setOriginalConnection(mImsPhoneConnection);
        assertNull(c.getCommunicator());
    }

    /**
     * Ensures an Ims connection does not use the D2D communicator when it is disabled.
     */
    @Test
    public void testDoNotSetupCommunicatorNoTransports() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        // Enable D2D comms.
        when(c.mMockResources.getBoolean(eq(
                R.bool.config_use_device_to_device_communication))).thenReturn(true);
        // But carrier disables transports.  Womp.
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORTS_DEVICE_TO_DEVICE_COMMUNICATION_USING_DTMF_BOOL,
                false);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORTS_DEVICE_TO_DEVICE_COMMUNICATION_USING_RTP_BOOL,
                false);
        c.setOriginalConnection(mImsPhoneConnection);
        assertNull(c.getCommunicator());
    }

    @Test
    public void testSetupRtpOnly() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        // Enable D2D comms.
        when(c.mMockResources.getBoolean(eq(
                R.bool.config_use_device_to_device_communication))).thenReturn(true);
        // But carrier disables transports.  Womp.
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORTS_DEVICE_TO_DEVICE_COMMUNICATION_USING_DTMF_BOOL,
                false);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORTS_DEVICE_TO_DEVICE_COMMUNICATION_USING_RTP_BOOL,
                true);
        c.setOriginalConnection(mImsPhoneConnection);
        assertNotNull(c.getCommunicator());
        assertEquals(1, c.getCommunicator().getTransportProtocols().size());
        assertTrue(c.getCommunicator().getTransportProtocols()
                .stream().anyMatch(p -> p instanceof RtpTransport));
    }

    @Test
    public void testHangupAfterRedial() throws Exception {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.hangup(DisconnectCause.LOCAL);
        verify(c.mMockRadioConnection).hangup();

        // hangup failed because redial was in progress... The new original connection has been sent
        // to the TelephonyConnection
        com.android.internal.telephony.Connection newMockRadioConnection =
                mock(com.android.internal.telephony.Connection.class);
        doReturn("5551212").when(c.mMockRadioConnection).getAddress();
        doReturn("5551212").when(newMockRadioConnection).getAddress();
        doReturn(Call.State.DIALING).when(newMockRadioConnection).getState();
        c.onOriginalConnectionRedialed(newMockRadioConnection);
        verify(newMockRadioConnection).hangup();
    }

    @Test
    public void testSetupDtmfOnly() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        // Enable D2D comms.
        when(c.mMockResources.getBoolean(eq(
                R.bool.config_use_device_to_device_communication))).thenReturn(true);
        // But carrier disables transports.  Womp.
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORTS_DEVICE_TO_DEVICE_COMMUNICATION_USING_DTMF_BOOL,
                true);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORTS_DEVICE_TO_DEVICE_COMMUNICATION_USING_RTP_BOOL,
                false);
        c.setOriginalConnection(mImsPhoneConnection);
        assertNotNull(c.getCommunicator());
        assertEquals(1, c.getCommunicator().getTransportProtocols().size());
        assertTrue(c.getCommunicator().getTransportProtocols()
                .stream().anyMatch(p -> p instanceof DtmfTransport));
    }

    @Test
    public void testCodecInIms() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        c.updateState();
        Bundle extras = c.getExtras();
        int codec = extras.getInt(Connection.EXTRA_AUDIO_CODEC, Connection.AUDIO_CODEC_NONE);
        assertEquals(codec, Connection.AUDIO_CODEC_AMR);
    }

    @Test
    public void testConferenceNotSupportedForDownGradedVideoCall() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        c.setIsVideoCall(false);
        c.setWasVideoCall(true);
        c.setDownGradeVideoCall(true);
        c.refreshConferenceSupported();
        assertFalse(c.isConferenceSupported());
        c.setDownGradeVideoCall(false);
        c.refreshConferenceSupported();
        assertTrue(c.isConferenceSupported());
    }

    /**
     * Tests to ensure that the presence of an ImsExternalConnection does not cause a crash in
     * TelephonyConnection due to an illegal cast.
     */
    @Test
    public void testImsExternalConnectionOnRefreshConference() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        c.setIsImsExternalConnection(true);
        try {
            c.refreshConferenceSupported();
        } catch (ClassCastException e) {
            fail("refreshConferenceSupported threw ClassCastException");
        }
    }

    /**
     * Tests TelephonyConnection#getCarrierConfig never returns a null given all cases that can
     * cause a potential null.
     */
    @Test
    public void testGetCarrierConfigBehaviorWithNull() throws Exception {
        TestTelephonyConnectionSimple c = new TestTelephonyConnectionSimple();

        // case: return a valid carrier config (good case)
        when(c.mPhoneGlobals.getCarrierConfigForSubId(c.getPhone().getSubId())).
                thenReturn(CarrierConfigManager.getDefaultConfig());
        assertNotNull(c.getCarrierConfig());

        // case: PhoneGlobals.getInstance().getCarrierConfigForSubId(int) returns null
        when(c.mPhoneGlobals.getCarrierConfigForSubId(c.getPhone().getSubId()))
                .thenReturn(null);
        assertNotNull(c.getCarrierConfig());

        // case: phone is null
        c.setMockPhone(null);
        assertNull(c.getPhone());
        assertNotNull(c.getCarrierConfig());
    }

    /**
     * Tests the behavior of TelephonyConnection#isRttMergeSupported(@NonNull PersistableBundle).
     * Note, the function should be able to handle an empty PersistableBundle and should NEVER
     * receive a null object as denoted in by @NonNull annotation.
     */
    @Test
    public void testIsRttMergeSupportedBehavior() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        //  ensure isRttMergeSupported(PersistableBundle) does not throw NPE when given an Empty PB
        assertFalse(c.isRttMergeSupported(new PersistableBundle()));

        // simulate the passing situation
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_ALLOW_MERGING_RTT_CALLS_BOOL,
                true);
        assertTrue(c.isRttMergeSupported(c.getCarrierConfig()));
    }

    @Test
    public void testDomainSelectionDisconnected() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);
        doReturn(Call.State.DISCONNECTED).when(mImsPhoneConnection)
                .getState();
        c.setTelephonyConnectionService(mTelephonyConnectionService);
        c.updateState();

        verify(mTelephonyConnectionService)
                .maybeReselectDomain(any(), any(), anyBoolean(), anyInt());
    }

    @Test
    public void testDomainSelectionDisconnected_NoRedial() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);
        doReturn(Call.State.DISCONNECTED).when(mImsPhoneConnection)
                .getState();
        c.setTelephonyConnectionService(mTelephonyConnectionService);
        doReturn(false).when(mTelephonyConnectionService)
                .maybeReselectDomain(any(), any(), anyBoolean(), anyInt());
        c.updateState();

        assertEquals(STATE_DISCONNECTED, c.getState());
    }

    @Test
    public void testDomainSelectionDisconnected_Redial() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);

        doReturn(Call.State.DISCONNECTED).when(mImsPhoneConnection)
                .getState();
        c.setTelephonyConnectionService(mTelephonyConnectionService);
        doReturn(true).when(mTelephonyConnectionService)
                .maybeReselectDomain(any(), any(), anyBoolean(), anyInt());
        c.resetOriginalConnectionCleared();
        c.updateState();

        assertNotEquals(STATE_DISCONNECTED, c.getState());
        assertTrue(c.isOriginalConnectionCleared());
    }

    @Test
    public void testDomainSelectionDisconnected_redial() {
        doReturn(true).when(mImsPhoneConnection).isRttEnabledForCall();
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.requestToClearOriginalConnection(true);
        c.setOriginalConnection(mImsPhoneConnection);

        doReturn(Call.State.DISCONNECTED).when(mImsPhoneConnection)
                .getState();
        c.setTelephonyConnectionService(mTelephonyConnectionService);
        doReturn(true).when(mTelephonyConnectionService)
                .maybeReselectDomain(any(), any(), anyBoolean(), anyInt());
        c.resetOriginalConnectionCleared();
        c.updateState();

        assertNotEquals(STATE_DISCONNECTED, c.getState());
        assertTrue(c.isOriginalConnectionCleared());
        // The connection properties are not updated in the DISCONNECTED state.
        // But, they are updated when redialing or domain selection is terminated.
        assertEquals(Connection.PROPERTY_IS_RTT,
                c.getConnectionProperties() & Connection.PROPERTY_IS_RTT);
    }

    @Test
    public void testDomainSelectionDisconnected_AlternateService() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);
        c.setIsImsConnection(true);
        doReturn(Call.State.DISCONNECTED).when(mImsPhoneConnection)
                .getState();
        doReturn(new ImsReasonInfo(CODE_SIP_ALTERNATE_EMERGENCY_CALL, 0, null))
                .when(mImsPhoneConnection).getImsReasonInfo();
        doReturn(getEmergencyNumber(EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE))
                .when(mImsPhoneConnection).getEmergencyNumberInfo();
        c.setTelephonyConnectionService(mTelephonyConnectionService);
        doReturn(true).when(mTelephonyConnectionService)
                .maybeReselectDomain(any(), any(), anyBoolean(), anyInt());
        c.updateState();

        Integer serviceCategory = c.getEmergencyServiceCategory();

        assertNotNull(serviceCategory);
        assertEquals(EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_POLICE,
                serviceCategory.intValue());
    }

    @Test
    public void testDomainSelectionDisconnected_SilentRedialEmergency() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);
        c.setIsImsConnection(true);
        doReturn(Call.State.DISCONNECTED).when(mImsPhoneConnection)
                .getState();
        doReturn(new ImsReasonInfo(CODE_LOCAL_CALL_CS_RETRY_REQUIRED,
                        EXTRA_CODE_CALL_RETRY_EMERGENCY, null))
                .when(mImsPhoneConnection).getImsReasonInfo();
        doReturn(getEmergencyNumber(EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_FIRE_BRIGADE))
                .when(mImsPhoneConnection).getEmergencyNumberInfo();
        c.setTelephonyConnectionService(mTelephonyConnectionService);
        doReturn(true).when(mTelephonyConnectionService)
                .maybeReselectDomain(any(), any(), anyBoolean(), anyInt());
        c.updateState();

        Integer serviceCategory = c.getEmergencyServiceCategory();

        assertNotNull(serviceCategory);
        assertEquals(EmergencyNumber.EMERGENCY_SERVICE_CATEGORY_FIRE_BRIGADE,
                serviceCategory.intValue());
    }

    // If the original connection was a network identified emergency call (NIE),
    // then the new connection in a redial should also be a NIE call.
    @Test
    public void testNetworkIdentifiedEmergencyRedial() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        doReturn(true).when(mImsPhoneConnection)
                .isNetworkIdentifiedEmergencyCall();
        c.setOriginalConnection(mImsPhoneConnection);
        assertTrue(c.shouldTreatAsEmergencyCall());
        assertTrue(c.isNetworkIdentifiedEmergencyCall());
    }

    @Test
    public void testMaybePersistDropsFgCallExtra() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);
        when(mImsPhoneConnection.isActiveCallDisconnectedOnAnswer()).thenReturn(false);

        // 1. Extra not set, config off -> extra should be removed
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SHOW_VOWIFI_DROP_DIALOG_ON_DSDS_BOOL, false);
        c.setOriginalConnection(mImsPhoneConnection);
        assertFalse(c.getExtras() != null && c.getExtras().containsKey(
                Connection.EXTRA_ANSWERING_DROPS_FG_CALL));

        // 2. Extra set (e.g. by Telecom), config on -> extra should be persisted
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SHOW_VOWIFI_DROP_DIALOG_ON_DSDS_BOOL, true);
        Bundle extras = new Bundle();
        extras.putBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL, true);
        c.putTelephonyExtras(extras);

        c.setOriginalConnection(mImsPhoneConnection);
        assertTrue(c.getExtras().getBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL));

        // 3. Extra set, config off -> extra should be removed
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SHOW_VOWIFI_DROP_DIALOG_ON_DSDS_BOOL, false);
        c.setOriginalConnection(mImsPhoneConnection);
        assertFalse(c.getExtras() != null && c.getExtras().containsKey(
                Connection.EXTRA_ANSWERING_DROPS_FG_CALL));
    }

    @Test
    @EnableFlags(Flags.FLAG_MAP_CS_REMOTE_HOLD_EVENTS)
    public void testSuppServiceNotification_RemoteHold_SendsTelecomEvent() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);

        // Capture the handler registered on the mock phone
        org.mockito.ArgumentCaptor<android.os.Handler> handlerCaptor =
                org.mockito.ArgumentCaptor.forClass(android.os.Handler.class);
        org.mockito.ArgumentCaptor<Integer> whatCaptor =
                org.mockito.ArgumentCaptor.forClass(Integer.class);
        verify(c.getPhone()).registerForSuppServiceNotification(
                handlerCaptor.capture(), whatCaptor.capture(), any());

        android.os.Handler handler = handlerCaptor.getValue();
        int what = whatCaptor.getValue();

        // Create a SuppServiceNotification for Remote Hold
        SuppServiceNotification ssn = new SuppServiceNotification();
        ssn.notificationType = SuppServiceNotification.NOTIFICATION_TYPE_CODE_2;
        ssn.code = SuppServiceNotification.CODE_2_CALL_ON_HOLD;

        // Trigger the handler
        android.os.AsyncResult ar = new android.os.AsyncResult(null, ssn, null);
        android.os.Message msg = handler.obtainMessage(what, ar);
        // Direct call to handleMessage is safe in unit test if we are on same thread
        handler.handleMessage(msg);

        // Verify that EVENT_CALL_REMOTELY_HELD was sent
        assertTrue(c.getLastConnectionEvents().contains(
                android.telecom.Connection.EVENT_CALL_REMOTELY_HELD));
    }

    @Test
    @EnableFlags(Flags.FLAG_MAP_CS_REMOTE_HOLD_EVENTS)
    public void testSuppServiceNotification_RemoteRetrieve_SendsTelecomEvent() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);

        org.mockito.ArgumentCaptor<android.os.Handler> handlerCaptor =
                org.mockito.ArgumentCaptor.forClass(android.os.Handler.class);
        org.mockito.ArgumentCaptor<Integer> whatCaptor =
                org.mockito.ArgumentCaptor.forClass(Integer.class);
        verify(c.getPhone()).registerForSuppServiceNotification(
                handlerCaptor.capture(), whatCaptor.capture(), any());

        android.os.Handler handler = handlerCaptor.getValue();
        int what = whatCaptor.getValue();

        // Create a SuppServiceNotification for Remote Retrieve
        SuppServiceNotification ssn = new SuppServiceNotification();
        ssn.notificationType = SuppServiceNotification.NOTIFICATION_TYPE_CODE_2;
        ssn.code = SuppServiceNotification.CODE_2_CALL_RETRIEVED;

        android.os.AsyncResult ar = new android.os.AsyncResult(null, ssn, null);
        android.os.Message msg = handler.obtainMessage(what, ar);
        handler.handleMessage(msg);

        // Verify that EVENT_CALL_REMOTELY_UNHELD was sent
        assertTrue(c.getLastConnectionEvents().contains(
                android.telecom.Connection.EVENT_CALL_REMOTELY_UNHELD));
    }

    /**
     * Tests that when RTT is terminated, the connection properties and capabilities are updated
     * correctly to reflect the new state.
     */
    @Test
    public void testRttTerminatedStateUpdate_Async() {
        assumeTrue(Flags.rttTerminationAsync());
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_IN_IMS_CALL_BOOL, true);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_IN_RTT_CALL_BOOL, false);
        when(mImsPhoneConnection.isRttEnabledForCall()).thenReturn(true);

        ArgumentCaptor<com.android.internal.telephony.Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(com.android.internal.telephony.Connection.Listener.class);
        c.setOriginalConnection(mImsPhoneConnection);
        verify(mImsPhoneConnection).addListener(listenerCaptor.capture());

        // Verify initial state has RTT property and hold is not allowed
        assertEquals(Connection.PROPERTY_IS_RTT,
                c.getConnectionProperties() & Connection.PROPERTY_IS_RTT);
        assertEquals(0,
                c.getConnectionCapabilities() & Connection.CAPABILITY_SUPPORT_HOLD);

        // Simulate RTT termination
        when(mImsPhoneConnection.isRttEnabledForCall()).thenReturn(false);
        listenerCaptor.getValue().onRttTerminated();
        waitForHandlerAction(c.getHandler(), 1000);

        // Verify final state does not have RTT property and hold is allowed
        assertEquals(0,
                c.getConnectionProperties() & Connection.PROPERTY_IS_RTT);
        assertEquals(Connection.CAPABILITY_SUPPORT_HOLD,
                c.getConnectionCapabilities() & Connection.CAPABILITY_SUPPORT_HOLD);
    }

    @EnableFlags(Flags.FLAG_DYNAMIC_DROPS_FG_CALL_EXTRA)
    @Test
    public void testMaybePersistDropsFgCallExtra_FlagEnabled_ConcurrentCallsPossible() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);
        when(mImsPhoneConnection.isActiveCallDisconnectedOnAnswer()).thenReturn(false);

        // Extra set, config on, but concurrent calls possible -> extra should be REMOVED
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SHOW_VOWIFI_DROP_DIALOG_ON_DSDS_BOOL, true);
        Bundle extras = new Bundle();
        extras.putBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL, true);
        c.putTelephonyExtras(extras);

        // Mock TelephonyManager to report concurrent calls possible
        when(c.mMockTelephonyManager.getMaxNumberOfSimultaneouslyActiveSims()).thenReturn(2);

        c.setOriginalConnection(mImsPhoneConnection);
        assertFalse(c.getExtras() != null && c.getExtras().containsKey(
                Connection.EXTRA_ANSWERING_DROPS_FG_CALL));
    }

    @DisableFlags(Flags.FLAG_DYNAMIC_DROPS_FG_CALL_EXTRA)
    @Test
    public void testMaybePersistDropsFgCallExtra_FlagDisabled_ConcurrentCallsPossible() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);
        when(mImsPhoneConnection.isActiveCallDisconnectedOnAnswer()).thenReturn(false);

        // Extra set, config on, concurrent calls possible, but flag disabled -> extra should be
        // PERSISTED
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SHOW_VOWIFI_DROP_DIALOG_ON_DSDS_BOOL, true);
        Bundle extras = new Bundle();
        extras.putBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL, true);
        c.putTelephonyExtras(extras);

        // Mock TelephonyManager to report concurrent calls possible
        when(c.mMockTelephonyManager.getMaxNumberOfSimultaneouslyActiveSims()).thenReturn(2);

        c.setOriginalConnection(mImsPhoneConnection);
        assertTrue(c.getExtras().getBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL));
    }

    @EnableFlags(Flags.FLAG_DYNAMIC_DROPS_FG_CALL_EXTRA)
    @Test
    public void testRatChangeTriggersRefreshAnsweringDropsFgCall() {
        TestTelephonyConnection c = new TestTelephonyConnection();

        com.android.internal.telephony.Connection mockRadioConnection =
                mock(com.android.internal.telephony.Connection.class);
        when(mockRadioConnection.getState()).thenReturn(Call.State.ACTIVE);
        when(mockRadioConnection.getCallRadioTech()).thenReturn(
                ServiceState.RIL_RADIO_TECHNOLOGY_IWLAN);
        when(mockRadioConnection.isActiveCallDisconnectedOnAnswer()).thenReturn(true);

        c.setOriginalConnection(mockRadioConnection);

        ArgumentCaptor<com.android.internal.telephony.Connection.Listener> listenerCaptor =
                ArgumentCaptor.forClass(com.android.internal.telephony.Connection.Listener.class);
        verify(mockRadioConnection).addListener(listenerCaptor.capture());
        com.android.internal.telephony.Connection.Listener listener = listenerCaptor.getValue();

        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SHOW_VOWIFI_DROP_DIALOG_ON_DSDS_BOOL, true);
        Bundle extras = new Bundle();
        extras.putBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL, true);
        c.putTelephonyExtras(extras);

        when(c.mMockTelephonyManager.getMaxNumberOfSimultaneouslyActiveSims()).thenReturn(1);

        c.setOriginalConnection(mockRadioConnection);
        assertTrue(c.getExtras().getBoolean(Connection.EXTRA_ANSWERING_DROPS_FG_CALL));

        // Mock to report concurrent calls possible
        when(c.mMockTelephonyManager.getMaxNumberOfSimultaneouslyActiveSims()).thenReturn(2);
        when(mockRadioConnection.isActiveCallDisconnectedOnAnswer()).thenReturn(false);

        // Simulate RAT change to LTE
        listener.onCallRadioTechChanged(ServiceState.RIL_RADIO_TECHNOLOGY_LTE);

        // Flush handler
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync();

        // Extra should be removed now
        assertFalse(c.getExtras() != null && c.getExtras().containsKey(
                Connection.EXTRA_ANSWERING_DROPS_FG_CALL));
    }

    @Test
    @EnableFlags(Flags.FLAG_SAFE_UPDATE_CONNECTION_EXTRAS)
    public void testUpdateExtras_safeRemappingWithoutCrash() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setOriginalConnection(mImsPhoneConnection);

        Bundle extras = new Bundle();
        extras.putString(ImsCallProfile.EXTRA_CHILD_NUMBER, "12345");
        extras.putString(ImsCallProfile.EXTRA_DISPLAY_TEXT, "Test Subject");
        extras.putString(ImsCallProfile.EXTRA_ADDITIONAL_SIP_INVITE_FIELDS, "sip:invite");
        extras.putString("custom_key", "custom_val");

        // Should not throw ArrayIndexOutOfBoundsException or ConcurrentModificationException
        c.updateExtras(extras);

        Bundle connectionExtras = c.getExtras();
        assertNotNull(connectionExtras);
        assertEquals("12345", connectionExtras.getString(Connection.EXTRA_CHILD_ADDRESS));
        assertEquals("Test Subject", connectionExtras.getString(Connection.EXTRA_CALL_SUBJECT));
        assertEquals("sip:invite", connectionExtras.getString(Connection.EXTRA_SIP_INVITE));
        assertEquals("custom_val", connectionExtras.getString("custom_key"));
        assertFalse(connectionExtras.containsKey(ImsCallProfile.EXTRA_CHILD_NUMBER));
        assertFalse(connectionExtras.containsKey(ImsCallProfile.EXTRA_DISPLAY_TEXT));
        assertFalse(connectionExtras.containsKey(
                ImsCallProfile.EXTRA_ADDITIONAL_SIP_INVITE_FIELDS));
    }

    @Test
    public void testSetOriginalConnection_clearsExtrasSynchronously() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_SUPPORT_ADD_CONFERENCE_PARTICIPANTS_BOOL, true);
        c.setOriginalConnection(mImsPhoneConnection);

        Bundle extras = new Bundle();
        extras.putBoolean(ImsCallProfile.EXTRA_CONFERENCE_AVAIL, false);
        extras.putBoolean(ImsCallProfile.EXTRA_EXTENDING_TO_CONFERENCE_SUPPORTED, false);
        c.updateExtras(extras);

        // When extras indicate extending to conference is not supported,
        // add-participant capability is disabled
        assertEquals(0, c.getConnectionCapabilities() & Connection.CAPABILITY_ADD_PARTICIPANT);

        // Setting a new original connection should synchronously clear extras
        ImsPhoneConnection newConn = mock(ImsPhoneConnection.class);
        when(newConn.getState()).thenReturn(Call.State.ACTIVE);
        when(newConn.getPhoneType()).thenReturn(PhoneConstants.PHONE_TYPE_IMS);

        c.setOriginalConnection(newConn);
        // Verify mOriginalConnectionExtras was cleared and did not retain stale false state,
        // restoring carrier capability
        assertEquals(Connection.CAPABILITY_ADD_PARTICIPANT,
                c.getConnectionCapabilities() & Connection.CAPABILITY_ADD_PARTICIPANT);
    }

    private EmergencyNumber getEmergencyNumber(int eccCategory) {
        return new EmergencyNumber("", "", "", eccCategory,
            new ArrayList<String>(),
            EmergencyNumber.EMERGENCY_NUMBER_SOURCE_NETWORK_SIGNALING,
            EmergencyNumber.EMERGENCY_CALL_ROUTING_UNKNOWN);
    }

    /**
     * Tests that when RTT is terminated, the connection properties and capabilities are updated
     * correctly to reflect the new state.
     */
    @Test
    public void testRttTerminatedStateUpdate_Sync() {
        assumeFalse(Flags.rttTerminationAsync());
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_IN_IMS_CALL_BOOL, true);
        c.getCarrierConfigBundle().putBoolean(
                CarrierConfigManager.KEY_ALLOW_HOLD_IN_RTT_CALL_BOOL, false);
        when(mImsPhoneConnection.isRttEnabledForCall()).thenReturn(true);
        c.setOriginalConnection(mImsPhoneConnection);

        // Verify initial state has RTT property and hold is not allowed
        assertEquals(Connection.PROPERTY_IS_RTT,
                c.getConnectionProperties() & Connection.PROPERTY_IS_RTT);
        assertEquals(0,
                c.getConnectionCapabilities() & Connection.CAPABILITY_SUPPORT_HOLD);

        // Simulate RTT termination
        when(mImsPhoneConnection.isRttEnabledForCall()).thenReturn(false);
        c.updateConnectionCapabilities();
        c.updateConnectionProperties();

        // Verify final state does not have RTT property and hold is allowed
        assertEquals(0,
                c.getConnectionProperties() & Connection.PROPERTY_IS_RTT);
        assertEquals(Connection.CAPABILITY_SUPPORT_HOLD,
                c.getConnectionCapabilities() & Connection.CAPABILITY_SUPPORT_HOLD);
    }

    /**
     * Verifies that when refreshDisableAddCall removes EXTRA_DISABLE_ADD_CALL,
     * removeTelephonyExtras is used so that registered TelephonyConnectionListeners
     * are notified of the removed extra.
     */
    @Test
    public void testRefreshDisableAddCall_removesExtra_notifiesListeners() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setIsImsConnection(true);
        c.setOriginalConnection(mImsPhoneConnection);

        // 1. Initially put EXTRA_DISABLE_ADD_CALL: true
        Bundle extras = new Bundle();
        extras.putBoolean(Connection.EXTRA_DISABLE_ADD_CALL, true);
        c.putTelephonyExtras(extras);
        assertTrue(c.getExtras().getBoolean(Connection.EXTRA_DISABLE_ADD_CALL));

        // 2. Register a mock TelephonyConnectionListener
        TelephonyConnection.TelephonyConnectionListener mockListener =
                mock(TelephonyConnection.TelephonyConnectionListener.class);
        c.addTelephonyConnectionListener(mockListener);

        // 3. Configure so shouldSetDisableAddCallExtra() returns false
        when(mImsPhoneConnection.shouldAllowAddCallDuringVideoCall()).thenReturn(true);

        // 4. Trigger refreshDisableAddCall (via updateState)
        c.updateState();

        // 5. Verify the extra is removed and the listener was notified
        assertFalse(c.getExtras() != null && c.getExtras().containsKey(
                Connection.EXTRA_DISABLE_ADD_CALL));
        ArgumentCaptor<java.util.List> captor = ArgumentCaptor.forClass(java.util.List.class);
        verify(mockListener).onExtrasRemoved(eq(c), captor.capture());
        assertTrue(captor.getValue().contains(Connection.EXTRA_DISABLE_ADD_CALL));
    }

    @Test
    public void testSetTelecomTelemetryId() {
        TestTelephonyConnection c = new TestTelephonyConnection();
        c.setTelecomTelemetryId(1234);
        c.setOriginalConnection(mImsPhoneConnection);

        verify(mImsPhoneConnection).setTelecomTelemetryId(1234);
    }

    @Test
    public void testSetOriginalConnection_readsTelemetryIdFromExtras() {
        mSetFlagsRule.disableFlags(android.telecom.flags.Flags.FLAG_CALL_METRICS_API);
        TestTelephonyConnection c = new TestTelephonyConnection();
        Bundle extras = new Bundle();
        extras.putInt(Constants.EXTRA_TELEMETRY_ID, 5678);
        c.setExtras(extras);
        c.setOriginalConnection(mImsPhoneConnection);

        assertEquals(5678, c.getTelecomTelemetryId());
        verify(mImsPhoneConnection).setTelecomTelemetryId(5678);
    }
}
