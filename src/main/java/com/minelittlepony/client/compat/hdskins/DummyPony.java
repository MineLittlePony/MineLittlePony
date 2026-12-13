package com.minelittlepony.client.compat.hdskins;

import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;

import com.minelittlepony.api.model.PreviewModel;
import com.minelittlepony.api.pony.*;
import com.minelittlepony.api.pony.meta.Race;
import com.minelittlepony.hdskins.client.gui.player.*;
import com.minelittlepony.hdskins.client.gui.player.skins.PlayerSkins;
import com.minelittlepony.hdskins.profile.SkinType;

import java.util.UUID;

/**
 * Dummy model used for the skin uploading screen.
 */
class DummyPony extends DummyPlayer implements PreviewModel, PonyManager.ForcedPony {

    public DummyPony(ClientWorld world, PlayerSkins<?> textures) {
        super(world, textures);
        setUuid(UUID.randomUUID()); // uuid must be random so animations aren't linked between the two previews
    }

    @Override
    public Identifier getForm() {
        if (getTextures().getPosture().getActiveSkinType() == MineLPHDSkins.seaponySkinType) {
            if (getTextures().get(SkinType.SKIN).isReady()
                    && !getTextures().get(MineLPHDSkins.seaponySkinType).isReady()
                    && Pony.getManager().getPony(getTextures().get(SkinType.SKIN).getId()).race() != Race.SEAPONY) {
                return PonyForm.DEFAULT;
            }
            return PonyForm.SEAPONY;
        }
        if (getTextures().getPosture().getActiveSkinType() == MineLPHDSkins.nirikSkinType) {
            return PonyForm.NIRIK;
        }
        return PonyForm.DEFAULT;
    }
}
