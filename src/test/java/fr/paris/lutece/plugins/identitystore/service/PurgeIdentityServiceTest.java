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

import junit.framework.TestCase;

/**
 * Tests the extraction of the client code from a demand_type_id
 */
public class PurgeIdentityServiceTest extends TestCase
{
    public void testExactClientCode( )
    {
        assertEquals( "A12-BC-DE-34", PurgeIdentityService.getClientCodeFromDemandTypeId( "A12-BC-DE-34" ) );
    }

    public void testClientCodeFollowedBySomethingElse( )
    {
        assertEquals( "A12-BC-DE-34", PurgeIdentityService.getClientCodeFromDemandTypeId( "A12-BC-DE-34_demande-xyz" ) );
        assertEquals( "A12-BC-DE-34", PurgeIdentityService.getClientCodeFromDemandTypeId( "A12-BC-DE-345" ) );
    }

    public void testLowerCaseClientCode( )
    {
        assertEquals( "a12-bc-de-34", PurgeIdentityService.getClientCodeFromDemandTypeId( "a12-bc-de-34" ) );
    }

    public void testSurroundingSpacesAreStripped( )
    {
        assertEquals( "A12-BC-DE-34", PurgeIdentityService.getClientCodeFromDemandTypeId( "  A12-BC-DE-34 suffix " ) );
    }

    public void testNumericDemandTypeId( )
    {
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "123" ) );
    }

    public void testBlankDemandTypeId( )
    {
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( null ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "" ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "   " ) );
    }

    public void testMalformedDemandTypeId( )
    {
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "foo" ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "A1-BC-DE-34" ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "A12-B1-DE-34" ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "A12-BC-DE-3" ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "A12_BC_DE_34" ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "1A2-BC-DE-34" ) );
        assertNull( PurgeIdentityService.getClientCodeFromDemandTypeId( "xA12-BC-DE-34" ) );
    }
}
