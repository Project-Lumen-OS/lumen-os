// SPDX-License-Identifier: LicenseRef-PolyForm-Noncommercial-1.0.0
package org.lumen.projector.picture;

/**
 * The user picture modes of the MT9681 family (stock newsettings CustomizeDataManager, every tree of the family:
 * image_mode_custom_base_diana / _athena3 / _dianahy and delete_image_mode_user_setting; feature.xml has no
 * support_custom_picture_mode, stock default on): GmTvManager 195 / 196 / 197 / 198 and setPictureMode of the id.
 */
public interface CustomPictureHal {
    /** CreateNewCustomImageMode(-1): a user mode from the mode in use, its id (-1 = none). */
    int customCreate() throws Exception;

    /** DeleteCustomImageMode(id): 1 = deleted. */
    int customDelete(int id) throws Exception;

    /** GetCustomImageModeMapping(id): the stock mode the user mode is based on. */
    int customBase(int id) throws Exception;

    /** SwitchCustomImageModeMapping(id, base). */
    int customBaseSet(int id, int base) throws Exception;

    /** setPictureMode(0, id) of a user mode (never a stock id of this model). */
    boolean customSelect(int id) throws Exception;
}
