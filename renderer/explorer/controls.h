#pragma once
#include "motion.h"
namespace voxy {
class Controls {
    XrActionSet set{};
    XrAction sticks[2]{};
    XrSession session{};
public:
    ~Controls(){if(set) xrDestroyActionSet(set);}
    bool attach(XrInstance instance,XrSession current){
        session=current;
        XrActionSetCreateInfo info{XR_TYPE_ACTION_SET_CREATE_INFO};
        strcpy(info.actionSetName,"navigation");
        strcpy(info.localizedActionSetName,"Navigation");
        if(XR_FAILED(xrCreateActionSet(instance,&info,&set))) return false;
        XrActionSuggestedBinding bindings[2]{};
        for(int i=0;i<2;i++){
            XrActionCreateInfo action{XR_TYPE_ACTION_CREATE_INFO};
            action.actionType=XR_ACTION_TYPE_VECTOR2F_INPUT;
            strcpy(action.actionName,i?"turn":"move");
            strcpy(action.localizedActionName,i?"Turn and fly":"Move");
            if(XR_FAILED(xrCreateAction(set,&action,&sticks[i]))) return false;
            bindings[i].action=sticks[i];
            const char* path=i?"/user/hand/right/input/thumbstick":"/user/hand/left/input/thumbstick";
            if(XR_FAILED(xrStringToPath(instance,path,&bindings[i].binding))) return false;
        }
        XrInteractionProfileSuggestedBinding profile{XR_TYPE_INTERACTION_PROFILE_SUGGESTED_BINDING};
        if(XR_FAILED(xrStringToPath(instance,"/interaction_profiles/oculus/touch_controller",&profile.interactionProfile))) return false;
        profile.countSuggestedBindings=2;
        profile.suggestedBindings=bindings;
        if(XR_FAILED(xrSuggestInteractionProfileBindings(instance,&profile))) return false;
        XrSessionActionSetsAttachInfo attach{XR_TYPE_SESSION_ACTION_SETS_ATTACH_INFO};
        attach.countActionSets=1;
        attach.actionSets=&set;
        return XR_SUCCEEDED(xrAttachSessionActionSets(session,&attach));
    }
    void sample(Motion& motion,bool focused){
        motion.move={};motion.look={};
        if(!focused){motion.reset();return;}
        XrActiveActionSet active{set,XR_NULL_PATH};
        XrActionsSyncInfo sync{XR_TYPE_ACTIONS_SYNC_INFO};
        sync.countActiveActionSets=1;
        sync.activeActionSets=&active;
        if(xrSyncActions(session,&sync)!=XR_SUCCESS) return;
        for(int i=0;i<2;i++){
            XrActionStateGetInfo get{XR_TYPE_ACTION_STATE_GET_INFO};
            get.action=sticks[i];
            XrActionStateVector2f value{XR_TYPE_ACTION_STATE_VECTOR2F};
            if(xrGetActionStateVector2f(session,&get,&value)==XR_SUCCESS && value.isActive)
                (i?motion.look:motion.move)=value.currentState;
        }
    }
};
}
