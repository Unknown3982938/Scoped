package com.scoped.app.overlay;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.ViewTreeLifecycleOwner;
import androidx.savedstate.SavedStateRegistry;
import androidx.savedstate.SavedStateRegistryController;
import androidx.savedstate.SavedStateRegistryOwner;
import androidx.savedstate.ViewTreeSavedStateRegistryOwner;

/**
 * Jetpack Compose needs a lifecycle and a saved-state registry to live in. An Activity provides
 * them, but the overlay lives in a Service, so this small class provides them instead.
 *
 * It is written in Java on purpose: the exact Kotlin/Java shape of these AndroidX interfaces
 * differs between library versions, while Java implements all of them identically.
 */
public final class OverlayOwner implements LifecycleOwner, SavedStateRegistryOwner {
    private final LifecycleRegistry lifecycleRegistry = new LifecycleRegistry(this);
    private final SavedStateRegistryController controller = SavedStateRegistryController.create(this);

    @NonNull
    @Override
    public Lifecycle getLifecycle() {
        return lifecycleRegistry;
    }

    @NonNull
    @Override
    public SavedStateRegistry getSavedStateRegistry() {
        return controller.getSavedStateRegistry();
    }

    /** Brings the owner to RESUMED so Compose starts composing and animating. */
    public void start() {
        controller.performAttach();
        controller.performRestore(null);
        lifecycleRegistry.setCurrentState(Lifecycle.State.CREATED);
        lifecycleRegistry.setCurrentState(Lifecycle.State.RESUMED);
    }

    public void stop() {
        lifecycleRegistry.setCurrentState(Lifecycle.State.DESTROYED);
    }

    /** Lets every ComposeView below {@code root} find this owner. */
    public static void attach(View root, OverlayOwner owner) {
        ViewTreeLifecycleOwner.set(root, owner);
        ViewTreeSavedStateRegistryOwner.set(root, owner);
    }
}
