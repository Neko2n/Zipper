package dev.nekotune.zipper.mixin.minecraft.client;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.server.packs.repository.Pack;

@Mixin(targets = "net.minecraft.client.gui.screens.packs.PackSelectionModel$EntryBase")
public interface PackSelectionModelEntryAccessor {

    @Accessor("pack")
    Pack zipper$getPack();
}
