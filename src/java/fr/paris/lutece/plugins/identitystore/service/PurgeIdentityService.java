/*
 * Copyright (c) 2002-2024, City of Paris
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions
 * are met:
 *
 *  1. Redistributions of source code must retain the above copyright notice
 *     and the following disclaimer.
 *
 *  2. Redistributions in binary form must reproduce the above copyright notice
 *     and the following disclaimer in the documentation and/or other materials
 *     provided with the distribution.
 *
 *  3. Neither the name of 'Mairie de Paris' nor 'Lutece' nor the names of its
 *     contributors may be used to endorse or promote products derived from
 *     this software without specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDERS OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 *
 * License 1.0
 */
package fr.paris.lutece.plugins.identitystore.service;

import static fr.paris.lutece.plugins.identitystore.service.identity.IdentityService.UPDATE_IDENTITY_EVENT_CODE;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;

import fr.paris.lutece.plugins.deviceregistration.v1.web.exception.DeviceRegistrationException;
import fr.paris.lutece.plugins.deviceregistration.v1.web.service.DeviceRegistrationService;
import fr.paris.lutece.plugins.grubusiness.business.demand.DemandType;
import fr.paris.lutece.plugins.grubusiness.business.web.rs.DemandDisplay;
import fr.paris.lutece.plugins.grubusiness.business.web.rs.DemandResult;
import fr.paris.lutece.plugins.grubusiness.business.web.rs.EnumGenericStatus;
import fr.paris.lutece.plugins.identitystore.business.contract.ServiceContract;
import fr.paris.lutece.plugins.identitystore.business.identity.Identity;
import fr.paris.lutece.plugins.identitystore.business.identity.IdentityHome;
import fr.paris.lutece.plugins.identitystore.service.contract.ServiceContractService;
import fr.paris.lutece.plugins.identitystore.service.identity.IdentityService;
import fr.paris.lutece.plugins.identitystore.service.listeners.IdentityStoreNotifyListenerService;
import fr.paris.lutece.plugins.identitystore.service.user.InternalUserService;
import fr.paris.lutece.plugins.identitystore.v3.web.rs.dto.common.AuthorType;
import fr.paris.lutece.plugins.identitystore.v3.web.rs.dto.common.RequestAuthor;
import fr.paris.lutece.plugins.identitystore.v3.web.rs.dto.common.ResponseStatusType;
import fr.paris.lutece.plugins.identitystore.v3.web.rs.dto.history.IdentityChangeType;
import fr.paris.lutece.plugins.identitystore.web.exception.ClientAuthorizationException;
import fr.paris.lutece.plugins.notificationstore.v1.web.service.NotificationStoreService;
import fr.paris.lutece.portal.service.datastore.DatastoreService;
import fr.paris.lutece.portal.service.security.AccessLogService;
import fr.paris.lutece.portal.service.security.AccessLoggerConstants;
import fr.paris.lutece.portal.service.spring.SpringContextService;
import fr.paris.lutece.portal.service.util.AppLogService;
import fr.paris.lutece.portal.service.util.AppPropertiesService;

public final class PurgeIdentityService
{
    public static final String KEY_INFOS_ARE_MISSING = "isInfosAreMissing";
    public static final String KEY_AT_LEAST_ONE_CS_FOUND = "isAtLeastOneServiceContractFound";

    public static final String DSKEY_IS_DRY_RUN = "identitystore.site_property.purgeIdentityDaemon.isDryRun";
    public static final String DSKEY_BATCH_LIMIT = "identitystore.site_property.purgeIdentityDaemon.batchLimit";
    private static final String PROPERTY_DEVICEREGISTRATION_ENDPOINT = "identitystore.deviceregistration.endpoint";
    private static final String IDENTITY_TYPE_MAIN = "main";
    private static final String IDENTITY_TYPE_MERGED = "merged";

    private final NotificationStoreService _notificationStoreService = SpringContextService.getBean( "notificationStore.notificationStoreService" );
    private final DeviceRegistrationService _deviceRegistrationService = SpringContextService.getBean( "identitystore.deviceRegistrationService" );
    private final IdentityStoreNotifyListenerService _identityStoreNotifyListenerService = IdentityStoreNotifyListenerService.instance( );

    private final int nMaxCguRetentionPeridodInMonths = AppPropertiesService.getPropertyInt( "daemon.purgeIdentityDaemon.maxCguRetentionPeridodInMonths", 120 ); 
    private boolean isWithGuidOnly = AppPropertiesService.getPropertyBoolean ( "daemon.purgeIdentityDaemon.withGuidOnly", true);
    private final List<String> excludedAppCodes = Arrays
	            .asList( AppPropertiesService.getProperty( "daemon.purgeIdentityDaemon.excluded.app.codes", "" ).split( "," ) );
    private final boolean isDryRun_default = AppPropertiesService.getPropertyBoolean( "daemon.purgeIdentityDaemon.dryRun", false ); 
    private final int batchLimit_default = AppPropertiesService.getPropertyInt( "daemon.purgeIdentityDaemon.batch.limit", 1000 );
	
    private static PurgeIdentityService _instance;

    
    /**
     * get instance 
     * 
     * @return the instance
     */
    public static PurgeIdentityService getInstance( )
    {
	if ( _instance == null )
	{
	    _instance = new PurgeIdentityService( );
	}
	return _instance;
    }

    /**
     * purge identities
     *
     * @return log {@link StringBuilder}
     */
    public String purge( final RequestAuthor daemonAuthor, final String daemonClientCode )
    {
	final StringBuilder msg = new StringBuilder( );
	
	String strIsDryRun = DatastoreService.getDataValue( DSKEY_IS_DRY_RUN, String.valueOf( isDryRun_default ) );
	boolean isDryRun = Boolean.valueOf( strIsDryRun );
	
	String strBatchLimit = DatastoreService.getDataValue( DSKEY_BATCH_LIMIT, String.valueOf( batchLimit_default ) );
	Integer batchLimit = Integer.parseInt( strBatchLimit );

	// the devices are purged only if the device registration end point is configured (checked once, not for each identity)
	final boolean isPurgeDevices = StringUtils.isNotBlank( AppPropertiesService.getProperty( PROPERTY_DEVICEREGISTRATION_ENDPOINT ) );
	if ( !isPurgeDevices )
	{
	    AppLogService.error( "PurgeIdentityDaemon - " + PROPERTY_DEVICEREGISTRATION_ENDPOINT
		    + " is not configured : the devices of the deleted identities are not purged" );
	    msg.append( PROPERTY_DEVICEREGISTRATION_ENDPOINT ).append( " is not configured : the devices of the deleted identities are not purged" )
		    .append( "\n" );
	}
	
	// search identities with a passed peremption date, not merged to a primary identity, and not associated to a MonParis account
	final List<Identity> expiredIdentities = IdentityHome.findExpiredNotMergedAndNotConnectedIdentities( 
		batchLimit, isWithGuidOnly );
	final Timestamp now = Timestamp.from( Instant.now( ) );
	final Timestamp olderCguRetentionDate = Timestamp.valueOf ( now.toLocalDateTime ( ).minusMonths ( nMaxCguRetentionPeridodInMonths ) );

	msg.append( expiredIdentities.size( ) ).append( " expired identities found" ).append( "\n" );

	for ( final Identity expiredIdentity : expiredIdentities )
	{
	    try
	    {
		final List<Identity> mergedIdentities = IdentityHome.findMergedIdentities( expiredIdentity.getId( ) );

		// Get Demands notifications associated to each identity or its merged ones
		DemandResult demandResult = _notificationStoreService.getListDemand( expiredIdentity.getCustomerId( ), null, null, null, null );
		final List<DemandDisplay> demandDisplayList = demandResult.getListDemandDisplay() == null ? new ArrayList<>() : new ArrayList<>(demandResult.getListDemandDisplay());
		for ( final Identity mergedIdentity : mergedIdentities )
		{
		    final DemandResult mergedDemands = _notificationStoreService.getListDemand( mergedIdentity.getCustomerId( ), null, null, null, null );
		    if ( mergedDemands.getListDemandDisplay( ) != null )
		    {
			demandDisplayList.addAll( mergedDemands.getListDemandDisplay( ) );
		    }
		}

		Map<String,Boolean> indicators = new HashMap<>( );
		indicators.put( KEY_AT_LEAST_ONE_CS_FOUND, false);
		indicators.put( KEY_INFOS_ARE_MISSING, false);

		// Calculate the new expiration date (date of demand last update + CGUs term)
		Timestamp demandExpirationDateMAX = expiredIdentity.getExpirationDate( );
		for ( final DemandDisplay demand : demandDisplayList )
		{
		    final Timestamp expirationDateFromDemand = checkExpirationDateByDemand( demand, 
			    indicators, excludedAppCodes, msg, _notificationStoreService );

		    // keep the max expiration date
		    if ( expirationDateFromDemand != null && demandExpirationDateMAX.before( expirationDateFromDemand ) )
		    {
			demandExpirationDateMAX = expirationDateFromDemand;
		    }
		}


		// check if expiredIdentity should be preserved or can be deleted
		if ( demandExpirationDateMAX.after( now ) )
		{
		    // expiration date calculated from most recent demand is later than today
		    // => update the expiration date of expiredIdentity : it will be deleted later
		    expiredIdentity.setExpirationDate( demandExpirationDateMAX );
		    IdentityHome.update( expiredIdentity );

		    // re-index and add history
		    IdentityStoreNotifyListenerService.instance( ).notifyListenersIdentityChange( IdentityChangeType.UPDATE, expiredIdentity,
			    "EXPIRATION_POSTPONED", StringUtils.EMPTY, daemonAuthor, daemonClientCode, Collections.emptyMap( ) );
		    AccessLogService.getInstance( ).info( AccessLoggerConstants.EVENT_TYPE_MODIFY, UPDATE_IDENTITY_EVENT_CODE,
			    InternalUserService.getInstance( ).getApiUser( daemonAuthor, daemonClientCode ), null, "PURGE_DAEMON" );

		    msg.append( "Identity expiration date updated : [" ).append( expiredIdentity.getCustomerId( ) ).append( "]" ).append( "\n" );
		}
		else if ( indicators.get( KEY_INFOS_ARE_MISSING ) && demandExpirationDateMAX.after( olderCguRetentionDate ) )
		{
		    // if infos are missing (but the maximum CGU retention period has not been reached)
		    if ( !indicators.get(  KEY_AT_LEAST_ONE_CS_FOUND ) )
		    {
			msg.append ( "No service contact found for identity [").append( expiredIdentity.getCustomerId( ) ).append ( "]\n");
		    }

		    // not enough infos to delete identity
		    msg.append( "Unsufficient infos to delete [" ).append( expiredIdentity.getCustomerId( ) ).append( "]" ).append( "\n" );

		    // Notify listeners 
		    _identityStoreNotifyListenerService.notifyListenersIdentityChange(IdentityChangeType.DELETION_ATTEMPT_FAILED, expiredIdentity, 
			    ResponseStatusType.UNAUTHORIZED.name(),ResponseStatusType.UNAUTHORIZED.name(), 
			    new RequestAuthor ("DAEMON", AuthorType.application.name ( ) ), "DAEMON", null);

		}
		else if ( isDryRun )
		{
		    // Dry run : test mode only (no deletion)
		    msg.append( "(Dry run) should Detete Identity [" ).append( expiredIdentity.getCustomerId( ) ).append( "]" )
		    	.append( " - Notified demands found : " ).append(  demandDisplayList.size( ) ).append( "\n" );
		    
		    if ( demandExpirationDateMAX.before( olderCguRetentionDate ) )
		    {
			 msg.append( " ( demand Expiration Date MAX = " ).append( demandExpirationDateMAX )
			 	.append( ") < MAX Cgu Retention Date = ").append( olderCguRetentionDate  )
			 	.append( " )" ).append( "\n" );
		    }
		    if ( isPurgeDevices )
		    {
			msg.append( "(Dry run) should delete the devices of identity [" ).append( expiredIdentity.getCustomerId( ) ).append( "] and of its " )
				.append( mergedIdentities.size( ) ).append( " merged identities" ).append( "\n" );
		    }
		}
		else 
		{
		    // delete first the devices (push notification tokens) of the identity and of its merged identities : a failure is only logged,
		    // the identity is deleted anyway (its deletion is mandatory, and no push can be sent to a deleted identity)
		    if ( isPurgeDevices )
		    {
			purgeDevices( expiredIdentity, mergedIdentities, msg );
		    }

		    // if the updated peremption date still passed, delete the identity (and children as merged identities,
		    // suspicious, attributes and attributes history, etc ...) EXCEPT the identity history
		    IdentityService.instance( ).delete( expiredIdentity.getCustomerId( ) );
		    msg.append( "Detete Identity [" ).append( expiredIdentity.getCustomerId( ) ).append( "]" )
		    	.append( " - Notified demands found : " ).append(  demandDisplayList.size( ) ).append( "\n" );
		    
		    if ( demandExpirationDateMAX.before( olderCguRetentionDate ) )
		    {
			 msg.append( " ( demand Expiration Date MAX = " ).append( demandExpirationDateMAX )
			 	.append( ") < MAX Cgu Retention Date = ").append( olderCguRetentionDate  )
			 	.append( " )" );
		    }
		    
		    if ( demandDisplayList.size( ) > 0 )
		    {
			// delete notifications
			_notificationStoreService.deleteNotificationByCuid( expiredIdentity.getCustomerId( ) );
			msg.append( "Notifications deleted for main identity [" ).append( expiredIdentity.getCustomerId( ) ).append( "]" ).append( "\n" );
			for ( final Identity mergedIdentity : mergedIdentities )
			{
			    _notificationStoreService.deleteNotificationByCuid( mergedIdentity.getCustomerId( ) );
			    msg.append( "Notifications deleted for merged identity [" ).append( mergedIdentity.getCustomerId( ) ).append( "]" ).append( "\n" );
			}
		    }
		}
	    }
	    catch( final Exception e )
	    {
		msg.append( "Daemon execution error for identity : " ).append( expiredIdentity.getCustomerId( ) ).append( " :: " ).append( e.getMessage( ) )
		.append( "\n" );
		return msg.toString( );
	    }
	}

	// return message for daemons
	return msg.toString( );
    }

    /**
     * Deletes the devices (push notification tokens) of an identity and of its merged identities, before the identity is deleted. A failure is
     * reported in the daemon log and does not stop the purge.
     *
     * @param identity
     *            the identity to delete
     * @param mergedIdentities
     *            its merged identities
     * @param msg
     *            the daemon log
     */
    private void purgeDevices( final Identity identity, final List<Identity> mergedIdentities, final StringBuilder msg )
    {
        purgeIdentityDevices( identity, IDENTITY_TYPE_MAIN, msg );
        for ( final Identity mergedIdentity : mergedIdentities )
        {
            purgeIdentityDevices( mergedIdentity, IDENTITY_TYPE_MERGED, msg );
        }
    }

    /**
     * Deletes the devices (push notification tokens) of one identity, registered with its customer id or its connection id, whatever the
     * application which registered them. A failure is reported in the daemon log.
     *
     * @param identity
     *            the identity
     * @param strIdentityType
     *            main or merged, for the log
     * @param msg
     *            the daemon log
     */
    private void purgeIdentityDevices( final Identity identity, final String strIdentityType, final StringBuilder msg )
    {
        final String strError = "Error while deleting the devices for " + strIdentityType + " identity [" + identity.getCustomerId( ) + "] :: ";
        try
        {
            final boolean bDeleted = _deviceRegistrationService.purgeCustomerRegistrations( identity.getCustomerId( ), identity.getConnectionId( ) );
            msg.append( bDeleted ? "Devices deleted for " : "No device found for " ).append( strIdentityType ).append( " identity [" )
                    .append( identity.getCustomerId( ) ).append( "]" ).append( "\n" );
        }
        catch( final DeviceRegistrationException e )
        {
            // the message describes the error (HTTP status, or unreachable API whose cause is already logged by HttpAccess)
            AppLogService.error( "PurgeIdentityDaemon - " + strError + e.getMessage( ) );
            msg.append( strError ).append( e.getMessage( ) ).append( "\n" );
        }
        catch( final RuntimeException e )
        {
            // unexpected error : logged with its stack trace
            AppLogService.error( "PurgeIdentityDaemon - " + strError + e.getMessage( ), e );
            msg.append( strError ).append( e.getMessage( ) ).append( "\n" );
        }
    }

    /**
     * get app code
     *
     * @param strTypeId
     *            the type id
     * @return the app code
     */
    public static String getAppCodeFromDemandTypeId( final String strTypeId, NotificationStoreService notificationStoreService )
    {
	DemandType demandType = notificationStoreService.getDemandType( strTypeId );

	if ( demandType != null )
	{
	    return demandType.getAppCode( );
	}

	return null;
    }

    /**
     * check Expiration Date By Demand
     * 
     * @param demand
     * @param isAtLeastOneServiceContractFound
     * @param isInfosAreMissing
     * @param excludedAppCodes
     * @param msg
     * @return 
     * @throws ClientAuthorizationException 
     */
    public static Timestamp checkExpirationDateByDemand( DemandDisplay demand, 
	    Map<String,Boolean> indicators, List<String> excludedAppCodes, StringBuilder msg,
	    NotificationStoreService notificationStoreService) throws ClientAuthorizationException
    {
	// ignore canceled demands
	if (demand.getDemand().getStatusId() == EnumGenericStatus.CANCELED.getStatusId()) {
	    return null;
	}

	final String appCode = getAppCodeFromDemandTypeId( demand.getDemand( ).getTypeId( ), notificationStoreService );

	// unknown app_code
	if ( appCode == null )
	{
	    msg.append( "Unknown AppCode for demand_type_id : ")
	    .append ( (demand.getDemand( ).getTypeId( )!=null?demand.getDemand( ).getTypeId( ):"") )
	    .append ( "\n" );
	    AppLogService.info( "CheckExpirationDate / Unknown AppCode for demand_type_id : "  
		    + (demand.getDemand( ).getTypeId( )!=null?demand.getDemand( ).getTypeId( ):"") );

	    indicators.put( KEY_INFOS_ARE_MISSING, true);
	    return null;
	}

	// ignore excluded app_codes
	if ( excludedAppCodes.contains( appCode.toUpperCase( ) ) )
	{
	    // do not consider notifications from excluded app_codes
	    return null;
	}

	final List<String> clientCodeList = ServiceContractService.instance( ).getClientCodesFromAppCode( appCode.toUpperCase( ) );

	int nbMonthsCGUsMAX = 0;
	for ( final String clientCode : clientCodeList )
	{
	    // if there is more than one client code for the app_code, keep the max value of cgus
	    Timestamp tscreate = new Timestamp( demand.getDemand( ).getCreationDate( ) );
	    Date demandCreationDate = Date.valueOf( tscreate.toLocalDateTime( ).toLocalDate( ) );

	    // search active service contract at notification date
	    ServiceContract sc = ServiceContractService.instance( ).getActiveServiceContractAtSpecificDate( clientCode, demandCreationDate );
	    if ( sc == null )
	    {
		try 
		{
		    // otherwise, consider the active service contract
		    sc = ServiceContractService.instance( ).getActiveServiceContract( clientCode );
		} 
		catch (ClientAuthorizationException e )
		{
		    // do nothing
		}
	    }

	    if ( sc != null )
	    {
		// at least one service contract found
		indicators.put( KEY_AT_LEAST_ONE_CS_FOUND, true); 

		if ( sc.getDataRetentionPeriodInMonths( ) > nbMonthsCGUsMAX )
		{
		    nbMonthsCGUsMAX = sc.getDataRetentionPeriodInMonths( );
		}
	    }
	    else
	    {
		// some informations are missing : this will be logged and stop deletion process
		indicators.put( KEY_INFOS_ARE_MISSING, true);
	    }
	}

	final ZonedDateTime demandDate = ZonedDateTime.ofInstant( Instant.ofEpochMilli( demand.getDemand( ).getModifyDate( ) ),
		ZoneId.systemDefault( ) );
	final Timestamp expirationDateFromDemand = Timestamp.from( demandDate.plusMonths( nbMonthsCGUsMAX ).toInstant( ) );

	return expirationDateFromDemand;
    }
}
